import base64
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

import deploy


def sample_live_template():
    return {
        "Resources": {
            "AboutFunctionAC87887C": {
                "Type": "AWS::Lambda::Function",
                "Properties": {
                    "Code": {
                        "S3Bucket": deploy.BUCKET,
                        "S3Key": "assets/old.jar",
                        "S3ObjectVersion": "v-old",
                    },
                    "Runtime": "java25",
                },
            },
            "AboutFunctionCurrentVersionOLD1": {
                "Type": "AWS::Lambda::Version",
                "Properties": {"FunctionName": {"Ref": "AboutFunctionAC87887C"}},
                "Metadata": {"aws:cdk:do-not-refactor": True},
                "DeletionPolicy": "Retain",
                "UpdateReplacePolicy": "Retain",
            },
            "AboutFunctionLive3BC9ADF2": {
                "Type": "AWS::Lambda::Alias",
                "Properties": {
                    "FunctionName": {"Ref": "AboutFunctionAC87887C"},
                    "FunctionVersion": {"Fn::GetAtt": ["AboutFunctionCurrentVersionOLD1", "Version"]},
                    "Name": "live",
                },
            },
            "RandomBibleVerseFunctionFDC072CB": {
                "Type": "AWS::Lambda::Function",
                "Properties": {
                    "Code": {
                        "S3Bucket": deploy.BUCKET,
                        "S3Key": "assets/old.jar",
                        "S3ObjectVersion": "v-old",
                    },
                    "Runtime": "java25",
                },
            },
            "RandomBibleVerseFunctionCurrentVersionOLD2": {
                "Type": "AWS::Lambda::Version",
                "Properties": {"FunctionName": {"Ref": "RandomBibleVerseFunctionFDC072CB"}},
                "DependsOn": ["DeployBibleVerseCustomResourceDE9B7344"],
                "DeletionPolicy": "Retain",
                "UpdateReplacePolicy": "Retain",
            },
            "RandomBibleVerseLive169430C5": {
                "Type": "AWS::Lambda::Alias",
                "Properties": {
                    "FunctionName": {"Ref": "RandomBibleVerseFunctionFDC072CB"},
                    "FunctionVersion": {
                        "Fn::GetAtt": ["RandomBibleVerseFunctionCurrentVersionOLD2", "Version"]
                    },
                    "Name": "live",
                },
            },
            "BibleVerseBucketF8938CE6": {
                "Type": "AWS::S3::Bucket",
                "Properties": {"BucketName": "bible-verse-data-files"},
            },
        }
    }


class DeployTests(unittest.TestCase):
    def test_publish_uploads_new_jar(self):
        with tempfile.TemporaryDirectory() as tmp:
            jar = Path(tmp) / "app.jar"
            jar.write_bytes(b"jar-bytes")
            calls = []

            def fake_aws(service, op, *args):
                calls.append((service, op, args))
                return {"VersionId": "ver-123"}

            result = deploy.publish(jar, aws_fn=fake_aws)
            expected_hex = hashlib.sha256(b"jar-bytes").hexdigest()
            expected_b64 = base64.b64encode(hashlib.sha256(b"jar-bytes").digest()).decode("ascii")
            self.assertEqual(result["s3_key"], f"assets/{expected_hex}.jar")
            self.assertEqual(result["s3_version_id"], "ver-123")
            self.assertEqual(result["code_sha256"], expected_b64)
            self.assertEqual(calls[0][:2], ("s3api", "put-object"))

    def test_publish_reuses_existing_jar_on_412(self):
        with tempfile.TemporaryDirectory() as tmp:
            jar = Path(tmp) / "app.jar"
            jar.write_bytes(b"same-bytes")
            expected_b64 = base64.b64encode(hashlib.sha256(b"same-bytes").digest()).decode("ascii")

            def fake_aws(service, op, *args):
                if op == "put-object":
                    raise subprocess.CalledProcessError(1, "aws", stderr="(PreconditionFailed)")
                if op == "head-object":
                    return {"VersionId": "ver-existing", "ChecksumSHA256": expected_b64}
                raise AssertionError(f"Unexpected call: {service} {op}")

            result = deploy.publish(jar, aws_fn=fake_aws)
            self.assertEqual(result["s3_version_id"], "ver-existing")

    def test_build_updated_template_only_changes_lambda_code_versions_and_aliases(self):
        live = sample_live_template()
        sha_hex = "a" * 64
        updated, version_ids = deploy.build_updated_template(
            live, f"assets/{sha_hex}.jar", "ver-new", "b64hash==", sha_hex
        )

        # Unrelated resources stay untouched
        self.assertEqual(
            updated["Resources"]["BibleVerseBucketF8938CE6"],
            live["Resources"]["BibleVerseBucketF8938CE6"],
        )

        for fid, info in deploy.FUNCTIONS.items():
            old_id, new_id = version_ids[fid]
            self.assertNotIn(old_id, updated["Resources"])
            self.assertIn(new_id, updated["Resources"])
            self.assertEqual(
                updated["Resources"][fid]["Properties"]["Code"],
                {"S3Bucket": deploy.BUCKET, "S3Key": f"assets/{sha_hex}.jar", "S3ObjectVersion": "ver-new"},
            )
            self.assertEqual(
                updated["Resources"][new_id]["Properties"],
                {"FunctionName": {"Ref": fid}, "CodeSha256": "b64hash=="},
            )
            self.assertEqual(updated["Resources"][new_id]["DeletionPolicy"], "Retain")
            self.assertEqual(updated["Resources"][new_id]["UpdateReplacePolicy"], "Retain")
            self.assertEqual(
                updated["Resources"][info["alias"]]["Properties"]["FunctionVersion"],
                {"Fn::GetAtt": [new_id, "Version"]},
            )

        # Preserves DependsOn on RandomBibleVerse version
        _, rand_new_id = version_ids["RandomBibleVerseFunctionFDC072CB"]
        self.assertEqual(
            updated["Resources"][rand_new_id]["DependsOn"],
            ["DeployBibleVerseCustomResourceDE9B7344"],
        )

    def test_deploy_skips_when_live_aliases_already_match(self):
        calls = []

        def fake_aws(service, op, *args):
            calls.append((service, op))
            if op == "describe-stacks":
                return {"Stacks": [{"StackStatus": "UPDATE_COMPLETE"}]}
            if op == "get-alias":
                return {"FunctionVersion": "7"}
            if op == "get-function-configuration":
                return {"CodeSha256": "same-hash=="}
            raise AssertionError(f"Unexpected call: {service} {op}")

        changed = deploy.deploy("assets/a.jar", "v1", "same-hash==", "a" * 64, aws_fn=fake_aws)
        self.assertFalse(changed)
        self.assertNotIn(("cloudformation", "create-change-set"), calls)

    def test_deploy_executes_single_change_set_and_verifies_live(self):
        live = sample_live_template()
        sha_hex = "b" * 64
        new_b64 = "new-hash=="
        state = {"executed": False, "describe_count": 0}
        cs_id = (
            "arn:aws:cloudformation:us-east-1:664759038511:"
            "changeSet/bible-isolated-update-java-bbbbbbbbbbbb-1/uuid"
        )

        def fake_aws(service, op, *args):
            if op == "describe-stacks":
                state["describe_count"] += 1
                if not state["executed"]:
                    return {
                        "Stacks": [
                            {
                                "StackStatus": "UPDATE_COMPLETE",
                                "LastUpdatedTime": "t0",
                                "ChangeSetId": "old-cs",
                            }
                        ]
                    }
                if state["describe_count"] == 2:
                    return {
                        "Stacks": [
                            {
                                "StackStatus": "UPDATE_IN_PROGRESS",
                                "LastUpdatedTime": "t1",
                                "ChangeSetId": cs_id,
                            }
                        ]
                    }
                return {
                    "Stacks": [
                        {
                            "StackStatus": "UPDATE_COMPLETE",
                            "LastUpdatedTime": "t2",
                            "ChangeSetId": cs_id,
                        }
                    ]
                }
            if op == "get-alias":
                return {"FunctionVersion": "8" if state["executed"] else "7"}
            if op == "get-function-configuration":
                return {
                    "CodeSha256": new_b64 if state["executed"] else "old-hash==",
                    "State": "Active",
                    "SnapStart": {"OptimizationStatus": "On"},
                }
            if op == "get-template":
                return {"TemplateBody": json.dumps(live)}
            if op == "create-change-set":
                idx = args.index("--change-set-name")
                self.assertTrue(args[idx + 1].startswith(deploy.CHANGE_SET_PREFIX))
                return {"Id": cs_id}
            if op == "describe-change-set":
                return {
                    "Status": "CREATE_COMPLETE",
                    "Changes": [
                        {
                            "ResourceChange": {
                                "Action": "Modify",
                                "LogicalResourceId": "AboutFunctionAC87887C",
                                "ResourceType": "AWS::Lambda::Function",
                                "Replacement": "False",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Modify",
                                "LogicalResourceId": "AboutFunctionLive3BC9ADF2",
                                "ResourceType": "AWS::Lambda::Alias",
                                "Replacement": "False",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Add",
                                "LogicalResourceId": f"AboutFunctionCurrentVersion{sha_hex[:32]}",
                                "ResourceType": "AWS::Lambda::Version",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Remove",
                                "LogicalResourceId": "AboutFunctionCurrentVersionOLD1",
                                "ResourceType": "AWS::Lambda::Version",
                                "PolicyAction": "Retain",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Modify",
                                "LogicalResourceId": "RandomBibleVerseFunctionFDC072CB",
                                "ResourceType": "AWS::Lambda::Function",
                                "Replacement": "False",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Modify",
                                "LogicalResourceId": "RandomBibleVerseLive169430C5",
                                "ResourceType": "AWS::Lambda::Alias",
                                "Replacement": "False",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Add",
                                "LogicalResourceId": f"RandomBibleVerseFunctionCurrentVersion{sha_hex[:32]}",
                                "ResourceType": "AWS::Lambda::Version",
                            }
                        },
                        {
                            "ResourceChange": {
                                "Action": "Remove",
                                "LogicalResourceId": "RandomBibleVerseFunctionCurrentVersionOLD2",
                                "ResourceType": "AWS::Lambda::Version",
                                "PolicyAction": "Retain",
                            }
                        },
                    ],
                }
            if op == "execute-change-set":
                state["executed"] = True
                return {}
            raise AssertionError(f"Unexpected call: {service} {op}")

        changed = deploy.deploy(
            f"assets/{sha_hex}.jar",
            "ver-new",
            new_b64,
            sha_hex,
            aws_fn=fake_aws,
            sleep_fn=lambda _: None,
        )
        self.assertTrue(changed)
        self.assertTrue(state["executed"])

    def test_validate_change_set_rejects_unrelated_resource(self):
        version_ids = {
            "AboutFunctionAC87887C": ("OLD1", "NEW1"),
            "RandomBibleVerseFunctionFDC072CB": ("OLD2", "NEW2"),
        }
        bad_cs = {
            "Changes": [
                {
                    "ResourceChange": {
                        "Action": "Modify",
                        "LogicalResourceId": "BibleVerseBucketF8938CE6",
                        "ResourceType": "AWS::S3::Bucket",
                        "Replacement": "False",
                    }
                }
            ]
        }
        with self.assertRaisesRegex(RuntimeError, "Unexpected change"):
            deploy.validate_change_set(bad_cs, version_ids)


if __name__ == "__main__":
    unittest.main()
