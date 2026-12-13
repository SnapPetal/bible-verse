# AGENTS.md

This file provides guidance to coding agents working with code in this repository.

## Build & Development Commands

### Java (from project root)

- `mvn clean verify` — build, test, and package (CI uses this)
- `mvn spotless:apply` — auto-format Java, POM, and Markdown (Palantir Java format)
- `mvn test -Dtest=AboutOnlyContextTests#aboutFunctionDoesNotLoadBibleData` — run a single test
- Output artifact: `target/bibleverse-2.0.0-aws.jar` (shaded JAR referenced by CDK)

### CDK Infrastructure (from `.infrastructure/`)

- `pnpm install && pnpm cdk synth` — synthesize CloudFormation
- `pnpm cdk deploy --all` — deploy to AWS
- `pnpm cdk diff` — preview changes
- `pnpm build` — typecheck with TypeScript 7 (`tsc --noEmit`)
- `pnpm test` — run CDK tests with Node's built-in test runner (`node --test`)

### Toolchain

`mise.toml` is the only tool-version source: Java Corretto 25, Maven 3.9, Node.js 24, pnpm 10.34.10. CI installs that file with `jdx/mise-action`. `packageManager` in `.infrastructure/package.json` is the same pnpm version.

## Architecture

Serverless REST API returning random Bible verses in English (BSB, WEB, ASV, FBV) and Greek (Neophytos Vamvas) translations, with optional `?versions=` query filtering.

**Request flow:** API Gateway v2 → Lambda (Spring Cloud Function adapter) → `RandomBibleVerseHandler` → pre-indexed in-memory verse data

**Key design decisions:**
- Bible XML files (`bsb`, `web`, `asv`, `fbv`, `greek`) live in `src/main/resources/bible/`, are bundled into the Lambda JAR, stream-parsed with StAX once at Lambda init, and pre-indexed into a flat immutable `List<IndexedVerse>` for O(1) random access with zero runtime S3 calls.
- SnapStart is enabled on both Lambdas with a published version + `live` alias. The API Gateway routes explicit `GET /` and `GET /about` paths to the aliases, not `$LATEST`.
- Two Lambdas share the shaded JAR. Each sets `SPRING_CLOUD_FUNCTION_DEFINITION` to one function: `randomBibleVerseHandler` (`GET /`) and `aboutHandler` (`GET /about`). The about function does not load the Bible XML.
- The Java app must be built (`mvn clean verify`) before `cdk deploy` since CDK references the JAR directly.

**Data files:** `src/main/resources/bible/{bsb,web,asv,fbv,greek}/bible.xml` — synced weekly from eBible.org (USFX) and Beblia (Greek Vamvas) via `scripts/sync_bible_xml.py` and `.github/workflows/sync-bible-xml.yml`.

## CI/CD

Application deployments run via `.github/workflows/java-release.yml` on pushes to `main` (touching Java/data/deploy files) or manual `workflow_dispatch`, serialized one at a time (`concurrency.cancel-in-progress: false`). It builds the JAR with `mvn clean verify`, uploads it to S3 with `scripts/deploy.py publish`, and updates both Lambda functions, published versions, and `live` aliases in one CloudFormation change set with `scripts/deploy.py deploy` through the dedicated Bible roles. The GitHub deploy role `GitHubActionsBibleVerseProdDeploy` lives in home-web's github-deploy-access app (CloudFormation stack `bible-verse-entry-stack`); this repo must not recreate it.

## Code Formatting

Spotless runs automatically during `mvn verify`. Run `mvn spotless:apply` before committing to avoid failures. Enforces Palantir Java format, POM sorting (by scope then groupId), and Flexmark for Markdown.

Maven Enforcer requires Maven 3.9+ and bans `com.amazonaws:aws-java-sdk*` artifacts so AWS service clients stay on AWS SDK for Java v2.
