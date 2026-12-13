# BibleVerse API

A RESTful API service that generates random Bible verses using Spring Boot and AWS Lambda. The service provides multiple English translations (**BSB**, **WEB**, **ASV**, **FBV**) and **Greek** (Neophytos Vamvas) text for each verse.

## Overview

BibleVerse is a cloud-native application that provides simple API endpoints to fetch random Bible verses. The service is deployed as AWS Lambda functions using Spring Cloud Function, with the open-licensed Bible XML files bundled on the classpath and indexed once during SnapStart initialization.

## Features

- **Random Bible Verse Generation**: Returns random verses from all 66 books (31,086 verses)
- **Multiple Text Versions**: Provides `BSB`, `WEB`, `ASV`, `FBV`, and `Greek` text with optional `?versions=` query filtering
- **RESTful API**: Clean HTTP endpoints with proper JSON responses
- **Serverless Architecture**: AWS Lambda (ARM64 + SnapStart) with API Gateway v2
- **Health Monitoring**: Built-in health check endpoint
- **CORS Support**: Cross-origin resource sharing enabled

## Technology Stack

- **Backend Framework**: Spring Boot 4.2
- **Language**: Java 25
- **Cloud Platform**: AWS
  - Lambda (serverless compute with ARM64 and SnapStart)
  - API Gateway v2 (HTTP API with stage throttling)
  - Route 53 (DNS)
  - ACM (SSL certificates)
- **Infrastructure**: AWS CDK (TypeScript 7 on Node.js 24)
- **Dependencies**:
  - Spring Cloud Function

## API Endpoints

### Base URL

```
https://bibleverse.thonbecker.com
```

### Endpoints

#### 1. Random Bible Verse

**GET** `/`

Returns a random Bible verse across all loaded translations (`BSB`, `WEB`, `ASV`, `FBV`, `Greek`).

Optional query parameter:
- `versions` (or `version`): comma-separated, case-insensitive list of translations to return, e.g. `GET /?versions=WEB,ASV,FBV,Greek` or `GET /?version=BSB`.

**Response:**

```json
{
  "book": "John",
  "chapter": "3",
  "verse": "16",
  "text": {
    "BSB": "For God so loved the world that He gave His one and only Son, that everyone who believes in Him shall not perish but have eternal life.",
    "WEB": "For God so loved the world, that he gave his only born Son, that whoever believes in him should not perish, but have eternal life.",
    "ASV": "For God so loved the world, that he gave his only begotten Son, that whosoever believeth on him should not perish, but have eternal life.",
    "FBV": "For God loved the world, and this is how: he gave his one and only Son, so that everyone who trusts in him shouldn't die, but have eternal life.",
    "Greek": "Οὕτω γὰρ ἠγάπησεν ὁ Θεὸς τὸν κόσμον, ὥστε ἔδωκε τὸν Υἱὸν αὑτοῦ τὸν μονογενῆ, διὰ νὰ μή ἀπολεσθῇ πᾶς ὁ πιστεύων εἰς αὐτόν, ἀλλὰ νὰ ἔχῃ ζωὴν αἰώνιον."
  }
}
```

#### 2. Health Check

**GET** `/about`

Returns service health information and build details.

**Response:**

```json
{
  "status": "healthy",
  "packageName": "Bible Verse",
  "version": "2.0.0",
  "time": "2024-01-15T10:30:00Z"
}
```

### Response Headers

All endpoints return:
- `Content-Type: application/json`
- `Access-Control-Allow-Origin: *`
- `Access-Control-Allow-Methods: GET, OPTIONS`
- `Access-Control-Allow-Headers: Content-Type`

## Setup and Deployment

### Prerequisites

- **mise**, which installs Java, Maven, Node.js, and pnpm from `mise.toml` (`mise install`)
- **AWS CLI** configured with appropriate permissions

### Local Development

1. **Clone the repository**

   ```bash
   git clone <repository-url>
   cd bible-verse
   ```
2. **Configure AWS credentials**

   ```bash
   aws configure
   ```
3. **Install local tools**

   ```bash
   mise install
   ```
4. **Build and test the application**

   ```bash
   mvn clean verify
   ```
5. **Test and synthesize CDK template**

   ```bash
   cd .infrastructure
   pnpm install
   pnpm build
   pnpm test
   pnpm cdk synth
   ```

### Deployment

1. **Deploy infrastructure changes to AWS**

   ```bash
   cd .infrastructure
   pnpm cdk deploy
   ```
2. **Verify deployment**

   ```bash
   curl https://bibleverse.thonbecker.com/about
   ```

### Infrastructure Components

The CDK stack creates:
- **Lambda Functions**: Two ARM64 SnapStart functions for `/` and `/about`
- **API Gateway v2**: HTTP API with custom domain, explicit routes, and throttling
- **S3 Bucket**: Private bucket for synced Bible text files
- **Route 53**: DNS configuration
- **ACM Certificate**: SSL certificate for HTTPS

## Development

### Code Quality

The project uses several tools to maintain code quality:
- **Spotless**: Code formatting with Palantir Java style
- **SortPOM**: Maven POM file organization
- **Maven Enforcer**: Blocks AWS SDK for Java v1 service artifacts and requires Maven 3.9+

### CI/CD

GitHub Actions installs the toolchain from `mise.toml` with `jdx/mise-action`. Application and Bible data changes pushed to `main` (or manual `workflow_dispatch`) run `.github/workflows/java-release.yml` one at a time, building with `mvn clean verify`, uploading the JAR with `scripts/deploy.py publish`, and updating both Lambdas in a single CloudFormation change set via `scripts/deploy.py deploy`. AWS authentication uses GitHub OIDC through `GitHubActionsBibleVerseProdDeploy` (managed in home-web's `bible-verse-entry-stack`), which assumes the scoped `BibleVerseCdkFilePublisher` and `BibleVerseCdkDeploy` roles. The pnpm version in `mise.toml` matches `packageManager` in `.infrastructure/package.json`.

### Project Structure

```
bible-verse/
├── src/main/
│   ├── java/com/thonbecker/bibleverse/
│   │   ├── BibleVerseApplication.java
│   │   ├── functions/           # Spring Cloud Functions
│   │   │   ├── AboutHandler.java
│   │   │   └── RandomBibleVerseHandler.java
│   │   ├── model/               # Response records
│   │   │   ├── AboutResponse.java
│   │   │   └── RandomBibleVerseResponse.java
│   │   └── service/             # Function activation condition
│   │       └── ConditionalOnRandomVerse.java
│   └── resources/bible/         # Bundled open-licensed Bible XML files
│       ├── bsb/bible.xml
│       ├── web/bible.xml
│       ├── asv/bible.xml
│       ├── fbv/bible.xml
│       └── greek/bible.xml
├── scripts/                     # Deploy & Bible XML sync scripts and tests
├── .infrastructure/             # AWS CDK code & Node.js tests
│   └── lib/
│       └── bibleverse-stack.ts
└── target/                      # Build artifacts
```

### Testing

Run the Java, scripts, and CDK test suites:

```bash
mvn test
python3 -m unittest discover -s scripts -p 'test_*.py'
pnpm --dir .infrastructure test
```

### Code Formatting

Format code using Spotless:

```bash
mvn spotless:apply
```

## JSON responses

Both handlers return Java records. Spring Cloud Function serializes them to JSON for API Gateway.

## Monitoring and Logs

- **CloudWatch Logs**: Lambda function logs with 3-day retention
- **Health Monitoring**: `/about` returns build details (`packageName`, `version`, `time`) and a `healthy` status.

## Security

- **HTTPS Only**: All endpoints use SSL/TLS encryption
- **CORS Configuration**: Configured for GET/OPTIONS requests
- **API Throttling**: Default stage rate and burst limits configured on API Gateway
- **Lambda Security**: Minimal IAM permissions following least privilege principle

## Bible Data Sources

Open-licensed Bible XML files live in `src/main/resources/bible/` and are bundled directly into the Lambda JAR. A weekly GitHub Action (`.github/workflows/sync-bible-xml.yml`) runs `scripts/sync_bible_xml.py`, verifies parsing with `mvn test`, and opens a pull request whenever upstream text updates; merging that PR automatically deploys the updated data.

|             Translation              |       File        |                                                   Source                                                   |       License       |
|--------------------------------------|-------------------|------------------------------------------------------------------------------------------------------------|---------------------|
| BSB (Berean Standard Bible)          | `bsb/bible.xml`   | [eBible.org `engbsb_usfx.zip`](https://ebible.org/Scriptures/engbsb_usfx.zip)                              | Public Domain (CC0) |
| WEB (World English Bible Updated)    | `web/bible.xml`   | [eBible.org `engwebu_usfx.zip`](https://ebible.org/Scriptures/engwebu_usfx.zip)                            | Public Domain       |
| ASV (American Standard Version 1901) | `asv/bible.xml`   | [eBible.org `eng-asv_usfx.zip`](https://ebible.org/Scriptures/eng-asv_usfx.zip)                            | Public Domain       |
| FBV (Free Bible Version)             | `fbv/bible.xml`   | [eBible.org `engfbv_usfx.zip`](https://ebible.org/Scriptures/engfbv_usfx.zip)                              | CC BY-SA 4.0        |
| Greek (Neophytos Vamvas 1770)        | `greek/bible.xml` | [Beblia/Holy-Bible-XML-Format](https://github.com/Beblia/Holy-Bible-XML-Format/blob/master/GreekBible.xml) | Public Domain       |

## License

This project is licensed under the MIT License.
