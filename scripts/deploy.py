#!/usr/bin/env python3
"""Deploy the BibleVerse shaded JAR to both Lambda functions via one CloudFormation update.

Uses the existing isolated AWS roles:
  - publish: BibleVerseCdkFilePublisher (uploads JAR to the asset bucket)
  - deploy:  BibleVerseCdkDeploy + BibleVerseCfnExecution (updates Functions, Versions, Aliases)
"""

import argparse
import base64
import copy
import hashlib
import json
import os
from pathlib import Path
import subprocess
import time

ACCOUNT = "664759038511"
REGION = "us-east-1"
BUCKET = "bible-verse-cdk-assets-664759038511-us-east-1"
STACK_ARN = (
    "arn:aws:cloudformation:us-east-1:664759038511:"
    "stack/bible-verse-stack/fa26c080-376d-11ed-b814-122748dfbf1b"
)
EXECUTOR_ROLE = f"arn:aws:iam::{ACCOUNT}:role/BibleVerseCfnExecution"
CHANGE_SET_PREFIX = "bible-isolated-update-java-"
STABLE_STACK_STATUSES = {"UPDATE_COMPLETE", "UPDATE_ROLLBACK_COMPLETE"}
IN_PROGRESS_STACK_STATUSES = {
    "UPDATE_IN_PROGRESS",
    "UPDATE_COMPLETE_CLEANUP_IN_PROGRESS",
}

FUNCTIONS = {
    "AboutFunctionAC87887C": {
        "name": "bible-verse-stack-AboutFunctionAC87887C-wAQ2Yfm0gK8F",
        "alias": "AboutFunctionLive3BC9ADF2",
        "version_prefix": "AboutFunctionCurrentVersion",
    },
    "RandomBibleVerseFunctionFDC072CB": {
        "name": "bible-verse-stack-RandomBibleVerseFunctionFDC072CB-gnvb3C8pZGqB",
        "alias": "RandomBibleVerseLive169430C5",
        "version_prefix": "RandomBibleVerseFunctionCurrentVersion",
    },
}


def aws(service, operation, *args):
    cmd = ["aws", service, operation, "--region", REGION, "--output", "json", "--no-cli-pager", *args]
    result = subprocess.run(cmd, check=True, capture_output=True, text=True)
    return json.loads(result.stdout) if result.stdout.strip() else {}


def jar_hashes(jar_path):
    data = Path(jar_path).read_bytes()
    if not data:
        raise ValueError("JAR file is empty")
    digest = hashlib.sha256(data).digest()
    return digest.hex(), base64.b64encode(digest).decode("ascii")


def write_github_outputs(values):
    output_path = os.environ.get("GITHUB_OUTPUT")
    if not output_path:
        return
    with open(output_path, "a", encoding="utf-8") as handle:
        for key, value in values.items():
            handle.write(f"{key}={value}\n")


def publish(jar_path, aws_fn=aws):
    sha_hex, sha_b64 = jar_hashes(jar_path)
    s3_key = f"assets/{sha_hex}.jar"

    try:
        response = aws_fn(
            "s3api",
            "put-object",
            "--bucket",
            BUCKET,
            "--key",
            s3_key,
            "--body",
            str(jar_path),
            "--expected-bucket-owner",
            ACCOUNT,
            "--server-side-encryption",
            "AES256",
            "--storage-class",
            "STANDARD",
            "--checksum-algorithm",
            "SHA256",
            "--checksum-sha256",
            sha_b64,
            "--if-none-match",
            "*",
        )
        version_id = response.get("VersionId")
    except subprocess.CalledProcessError as err:
        stderr = err.stderr or ""
        if "PreconditionFailed" not in stderr and "(412)" not in stderr:
            raise
        head = aws_fn(
            "s3api",
            "head-object",
            "--bucket",
            BUCKET,
            "--key",
            s3_key,
            "--expected-bucket-owner",
            ACCOUNT,
            "--checksum-mode",
            "ENABLED",
        )
        if head.get("ChecksumSHA256") != sha_b64:
            raise RuntimeError("Existing S3 artifact checksum does not match built JAR")
        version_id = head.get("VersionId")

    if not version_id or version_id == "null":
        raise RuntimeError("S3 did not return an object VersionId")

    result = {
        "s3_key": s3_key,
        "s3_version_id": version_id,
        "code_sha256": sha_b64,
        "sha256_hex": sha_hex,
    }
    write_github_outputs(result)
    print(f"Published {s3_key} (version {version_id})")
    return result


def get_live_code_sha256(aws_fn=aws):
    hashes = {}
    for fid, info in FUNCTIONS.items():
        alias = aws_fn("lambda", "get-alias", "--function-name", info["name"], "--name", "live")
        version = alias["FunctionVersion"]
        config = aws_fn(
            "lambda",
            "get-function-configuration",
            "--function-name",
            info["name"],
            "--qualifier",
            version,
        )
        hashes[fid] = (version, config.get("CodeSha256"))
    return hashes


def build_updated_template(live_template, s3_key, s3_version_id, code_sha256, sha256_hex, run_suffix=""):
    updated = copy.deepcopy(live_template)
    resources = updated["Resources"]
    code = {
        "S3Bucket": BUCKET,
        "S3Key": s3_key,
        "S3ObjectVersion": s3_version_id,
    }
    version_ids = {}

    for fid, info in FUNCTIONS.items():
        alias_props = resources[info["alias"]]["Properties"]
        old_version_id = alias_props["FunctionVersion"]["Fn::GetAtt"][0]
        old_version = resources[old_version_id]
        if old_version.get("DeletionPolicy") != "Retain" or old_version.get("UpdateReplacePolicy") != "Retain":
            raise RuntimeError(f"Expected {old_version_id} to have Retain policies")

        new_version_id = f"{info['version_prefix']}{sha256_hex[:32]}"
        if new_version_id == old_version_id or new_version_id in resources:
            suffix = "".join(ch for ch in str(run_suffix) if ch.isalnum()) or str(int(time.time()))
            new_version_id = f"{info['version_prefix']}{sha256_hex[:20]}{suffix}"

        resources[fid]["Properties"]["Code"] = copy.deepcopy(code)

        new_version = copy.deepcopy(old_version)
        new_version["Properties"] = {
            "FunctionName": {"Ref": fid},
            "CodeSha256": code_sha256,
        }
        resources[new_version_id] = new_version
        alias_props["FunctionVersion"] = {"Fn::GetAtt": [new_version_id, "Version"]}
        del resources[old_version_id]
        version_ids[fid] = (old_version_id, new_version_id)

    return updated, version_ids


def validate_change_set(changeset, version_ids):
    expected = {}
    for fid, info in FUNCTIONS.items():
        old_id, new_id = version_ids[fid]
        expected[fid] = ("Modify", "AWS::Lambda::Function")
        expected[info["alias"]] = ("Modify", "AWS::Lambda::Alias")
        expected[new_id] = ("Add", "AWS::Lambda::Version")
        expected[old_id] = ("Remove", "AWS::Lambda::Version")

    seen = set()
    for item in changeset.get("Changes", []):
        change = item["ResourceChange"]
        logical_id = change["LogicalResourceId"]
        action = change["Action"]
        resource_type = change["ResourceType"]
        if logical_id not in expected or (action, resource_type) != expected[logical_id]:
            raise RuntimeError(f"Unexpected change: {action} {resource_type} {logical_id}")
        if action == "Modify" and change.get("Replacement") != "False":
            raise RuntimeError(f"Unexpected replacement on {logical_id}")
        if action == "Remove" and change.get("PolicyAction") != "Retain":
            raise RuntimeError(f"Old version {logical_id} would not be retained")
        seen.add(logical_id)

    if seen != set(expected):
        missing = sorted(set(expected) - seen)
        raise RuntimeError(f"Change set missing expected resources: {missing}")


def wait_for_change_set(change_set_id, aws_fn=aws, sleep_fn=time.sleep):
    for _ in range(120):
        result = aws_fn(
            "cloudformation",
            "describe-change-set",
            "--stack-name",
            STACK_ARN,
            "--change-set-name",
            change_set_id,
            "--include-property-values",
        )
        status = result.get("Status")
        if status == "CREATE_COMPLETE":
            return result
        if status not in ("CREATE_PENDING", "CREATE_IN_PROGRESS"):
            raise RuntimeError(f"Change set failed: {status} ({result.get('StatusReason', '')})")
        sleep_fn(5)
    raise TimeoutError("Timed out waiting for CloudFormation change set")


def wait_for_stack_update(change_set_id, before_state, aws_fn=aws, sleep_fn=time.sleep):
    progressed = False
    for _ in range(180):
        stack = aws_fn("cloudformation", "describe-stacks", "--stack-name", STACK_ARN)["Stacks"][0]
        status = stack["StackStatus"]
        current_state = (stack.get("LastUpdatedTime"), stack.get("ChangeSetId"))
        if current_state != before_state:
            progressed = True
        if progressed and status == "UPDATE_COMPLETE":
            return stack
        if progressed and status not in IN_PROGRESS_STACK_STATUSES:
            raise RuntimeError(
                f"Stack update failed with status {status} (change set {change_set_id})"
            )
        if not progressed and status not in STABLE_STACK_STATUSES and status not in IN_PROGRESS_STACK_STATUSES:
            raise RuntimeError(f"Unexpected stack status: {status}")
        sleep_fn(5)
    raise TimeoutError("Timed out waiting for CloudFormation stack update")


def deploy(s3_key, s3_version_id, code_sha256, sha256_hex, aws_fn=aws, sleep_fn=time.sleep):
    stack = aws_fn("cloudformation", "describe-stacks", "--stack-name", STACK_ARN)["Stacks"][0]
    if stack["StackStatus"] not in STABLE_STACK_STATUSES:
        raise RuntimeError(f"Stack is not in a stable state: {stack['StackStatus']}")

    live_hashes = get_live_code_sha256(aws_fn)
    if all(current_sha == code_sha256 for _, current_sha in live_hashes.values()):
        print("Both Lambda live aliases already run this JAR; skipping deploy.")
        return False

    raw_template = aws_fn(
        "cloudformation",
        "get-template",
        "--stack-name",
        STACK_ARN,
        "--template-stage",
        "Original",
    )["TemplateBody"]
    live_template = json.loads(raw_template) if isinstance(raw_template, str) else raw_template

    run_suffix = os.environ.get("GITHUB_RUN_ID", str(int(time.time())))
    updated_template, version_ids = build_updated_template(
        live_template, s3_key, s3_version_id, code_sha256, sha256_hex, run_suffix=run_suffix
    )
    template_body = json.dumps(updated_template, sort_keys=True, separators=(",", ":"))
    if len(template_body.encode("utf-8")) > 51200:
        raise RuntimeError("Updated template exceeds CloudFormation inline template limit (51200 bytes)")

    change_set_name = f"{CHANGE_SET_PREFIX}{sha256_hex[:12]}-{run_suffix}"
    created = aws_fn(
        "cloudformation",
        "create-change-set",
        "--stack-name",
        STACK_ARN,
        "--change-set-name",
        change_set_name,
        "--change-set-type",
        "UPDATE",
        "--role-arn",
        EXECUTOR_ROLE,
        "--capabilities",
        "CAPABILITY_NAMED_IAM",
        "--template-body",
        template_body,
    )
    change_set_id = created["Id"]
    changeset = wait_for_change_set(change_set_id, aws_fn=aws_fn, sleep_fn=sleep_fn)
    validate_change_set(changeset, version_ids)

    before_state = (stack.get("LastUpdatedTime"), stack.get("ChangeSetId"))
    aws_fn(
        "cloudformation",
        "execute-change-set",
        "--stack-name",
        STACK_ARN,
        "--change-set-name",
        change_set_id,
    )
    wait_for_stack_update(change_set_id, before_state, aws_fn=aws_fn, sleep_fn=sleep_fn)

    for fid, info in FUNCTIONS.items():
        alias = aws_fn("lambda", "get-alias", "--function-name", info["name"], "--name", "live")
        version = alias["FunctionVersion"]
        config = aws_fn(
            "lambda",
            "get-function-configuration",
            "--function-name",
            info["name"],
            "--qualifier",
            version,
        )
        if config.get("CodeSha256") != code_sha256:
            raise RuntimeError(f"{fid}:live (v{version}) CodeSha256 mismatch after deploy")
        if config.get("State") != "Active" or config.get("SnapStart", {}).get("OptimizationStatus") != "On":
            raise RuntimeError(f"{fid}:live (v{version}) is not Active with SnapStart On")
        print(f"Verified {fid}:live -> version {version}")

    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    pub = subparsers.add_parser("publish", help="Upload the shaded JAR to the S3 asset bucket")
    pub.add_argument("--jar", type=Path, default=Path("target/bibleverse-2.0.0-aws.jar"))

    dep = subparsers.add_parser("deploy", help="Update both Lambdas via one CloudFormation change set")
    dep.add_argument("--s3-key", required=True)
    dep.add_argument("--s3-version-id", required=True)
    dep.add_argument("--code-sha256", required=True)
    dep.add_argument("--sha256-hex", required=True)

    args = parser.parse_args()
    if args.command == "publish":
        publish(args.jar)
    else:
        deploy(args.s3_key, args.s3_version_id, args.code_sha256, args.sha256_hex)


if __name__ == "__main__":
    main()
