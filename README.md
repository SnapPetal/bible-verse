# BibleVerse API

A RESTful API service that generates random Bible verses using Spring Boot and AWS Lambda. The service provides both CSB (Christian Standard Bible) and Greek text for each verse.

## Overview

BibleVerse is a cloud-native application that provides simple API endpoints to fetch random Bible verses. The service is deployed as AWS Lambda functions using Spring Cloud Function and uses S3 for data storage.

## Features

- **Random Bible Verse Generation**: Returns random verses from the entire Bible
- **Multiple Text Versions**: Provides both CSB and Greek text
- **RESTful API**: Clean HTTP endpoints with proper JSON responses
- **Serverless Architecture**: AWS Lambda (ARM64 + SnapStart) with API Gateway v2
- **Cloud-Native**: S3 integration for data storage
- **Health Monitoring**: Built-in health check endpoint
- **CORS Support**: Cross-origin resource sharing enabled

## Technology Stack

- **Backend Framework**: Spring Boot 4.2
- **Language**: Java 25
- **Cloud Platform**: AWS
  - Lambda (serverless compute with ARM64 and SnapStart)
  - API Gateway v2 (HTTP API with stage throttling)
  - S3 (data storage)
  - Route 53 (DNS)
  - ACM (SSL certificates)
- **Infrastructure**: AWS CDK (TypeScript 7 on Node.js 24)
- **Dependencies**:
  - Spring Cloud Function
  - AWS SDK for Java v2 (`url-connection-client`)

## API Endpoints

### Base URL

```
https://bibleverse.thonbecker.com
```

### Endpoints

#### 1. Random Bible Verse

**GET** `/`

Returns a random Bible verse with both CSB and Greek text.

**Response:**

```json
{
  "book": "John",
  "chapter": "3",
  "verse": "16",
  "text": {
    "CSB": "For God loved the world in this way: He gave his one and only Son, so that everyone who believes in him will not perish but have eternal life.",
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
- **S3 Bucket**: Data storage for Bible text files
- **Route 53**: DNS configuration
- **ACM Certificate**: SSL certificate for HTTPS

## Development

### Code Quality

The project uses several tools to maintain code quality:
- **Spotless**: Code formatting with Palantir Java style
- **SortPOM**: Maven POM file organization
- **Maven Enforcer**: Blocks AWS SDK for Java v1 service artifacts and requires Maven 3.9+

### CI/CD

GitHub Actions installs the toolchain from `mise.toml` with `jdx/mise-action`. Application changes pushed to `main` (or manual `workflow_dispatch`) run `.github/workflows/java-release.yml` one at a time, building with `mvn clean verify`, uploading the JAR with `scripts/deploy.py publish`, and updating both Lambdas in a single CloudFormation change set via `scripts/deploy.py deploy`. AWS authentication uses GitHub OIDC through `GitHubActionsBibleVerseProdDeploy` (managed in home-web's `bible-verse-entry-stack`), which assumes the scoped `BibleVerseCdkFilePublisher` and `BibleVerseCdkDeploy` roles. The pnpm version in `mise.toml` matches `packageManager` in `.infrastructure/package.json`.

### Project Structure

```
bible-verse/
├── src/main/java/com/thonbecker/bibleverse/
│   ├── BibleVerseApplication.java
│   ├── functions/           # Spring Cloud Functions
│   │   ├── AboutHandler.java
│   │   └── RandomBibleVerseHandler.java
│   ├── model/              # Response records
│   │   ├── AboutResponse.java
│   │   └── RandomBibleVerseResponse.java
│   └── service/            # Business logic
│       ├── BibleVerseProperties.java
│       ├── ConditionalOnRandomVerse.java
│       └── FileService.java
├── scripts/                # Serialized Lambda deployment script & tests
├── .infrastructure/        # AWS CDK code & Node.js tests
│   └── lib/
│       └── bibleverse-stack.ts
└── target/                 # Build artifacts
```

### Testing

Run the Java, deploy script, and CDK test suites:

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
- **Health Monitoring**: `/about` returns build details (`packageName`, `version`, `time`) and a `healthy` status. It does not check S3.

## Security

- **HTTPS Only**: All endpoints use SSL/TLS encryption
- **CORS Configuration**: Configured for GET/OPTIONS requests
- **API Throttling**: Default stage rate and burst limits configured on API Gateway
- **S3 Security**: Private bucket with SSE-S3 encryption, TLS 1.2 or newer, and IAM access limited to the random-verse function
- **Lambda Security**: Minimal IAM permissions following least privilege principle

## Bible Data Sources

Bible text files are stored as XML in `.infrastructure/lib/data/files/` and deployed to S3. A weekly GitHub Action (`.github/workflows/sync-bible-xml.yml`) checks upstream, verifies parsing with `mvn test`, and opens a pull request if any file changed.

|          Translation           |       File        |                                                     Source                                                      |
|--------------------------------|-------------------|-----------------------------------------------------------------------------------------------------------------|
| CSB (Christian Standard Bible) | `csb/bible.xml`   | [Beblia/Holy-Bible-XML-Format](https://github.com/Beblia/Holy-Bible-XML-Format/blob/master/EnglishCSBBible.xml) |
| Greek (Neophytos Vamvas 1770)  | `greek/bible.xml` | [Beblia/Holy-Bible-XML-Format](https://github.com/Beblia/Holy-Bible-XML-Format/blob/master/GreekBible.xml)      |

## License

This project is licensed under the MIT License.
