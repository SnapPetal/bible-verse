import assert from 'node:assert/strict';
import test from 'node:test';
import * as cdk from 'aws-cdk-lib';
import { Match, Template } from 'aws-cdk-lib/assertions';
import { BibleVerseStack } from '../lib/bibleverse-stack.ts';

test('S3 bucket is private, encrypted, and TLS-only', () => {
  const template = synth();

  template.hasResourceProperties('AWS::S3::Bucket', {
    PublicAccessBlockConfiguration: {
      BlockPublicAcls: true,
      BlockPublicPolicy: true,
      IgnorePublicAcls: true,
      RestrictPublicBuckets: true,
    },
    BucketEncryption: {
      ServerSideEncryptionConfiguration: [
        {
          ServerSideEncryptionByDefault: {
            SSEAlgorithm: 'AES256',
          },
        },
      ],
    },
  });

  template.hasResourceProperties('AWS::S3::BucketPolicy', {
    PolicyDocument: {
      Statement: Match.arrayWith([
        Match.objectLike({
          Effect: 'Deny',
          Condition: { Bool: { 'aws:SecureTransport': 'false' } },
        }),
        Match.objectLike({
          Effect: 'Deny',
          Condition: { NumericLessThan: { 's3:TlsVersion': 1.2 } },
        }),
      ]),
    },
  });
});

test('only the random-verse function reads the Bible bucket and both use ARM64', () => {
  const template = synth();

  template.hasResourceProperties('AWS::Lambda::Function', {
    Runtime: 'java25',
    Architectures: ['arm64'],
    MemorySize: 1024,
    Timeout: 10,
    Environment: {
      Variables: Match.objectLike({
        SPRING_CLOUD_FUNCTION_DEFINITION: 'randomBibleVerseHandler',
        BIBLEVERSE_S3_BUCKET_NAME: { Ref: Match.anyValue() },
      }),
    },
  });

  template.hasResourceProperties('AWS::Lambda::Function', {
    Runtime: 'java25',
    Architectures: ['arm64'],
    MemorySize: 512,
    Timeout: 10,
    Environment: {
      Variables: {
        SPRING_CLOUD_FUNCTION_DEFINITION: 'aboutHandler',
      },
    },
  });

  const policyText = JSON.stringify(template.findResources('AWS::IAM::Policy'));
  assert.ok(policyText.includes('s3:GetObject'));
  assert.ok(policyText.includes('RandomBibleVerseFunctionServiceRole'));
  assert.ok(!policyText.includes('AboutFunctionServiceRole'));
});

test('API defines explicit GET routes, throttling, and request-only CORS headers', () => {
  const template = synth();

  const routes = Object.values(template.findResources('AWS::ApiGatewayV2::Route')).map(
    (resource) => resource.Properties?.RouteKey,
  );
  assert.deepEqual(routes.sort(), ['GET /', 'GET /about']);

  template.hasResourceProperties('AWS::ApiGatewayV2::Api', {
    CorsConfiguration: {
      AllowHeaders: ['Content-Type'],
      AllowMethods: ['GET', 'OPTIONS'],
      AllowOrigins: ['*'],
    },
  });

  template.hasResourceProperties('AWS::ApiGatewayV2::Stage', {
    DefaultRouteSettings: {
      ThrottlingBurstLimit: 50,
      ThrottlingRateLimit: 25,
    },
  });
});

function synth() {
  const app = new cdk.App();
  const stack = new BibleVerseStack(app, 'MyTestStack');
  return Template.fromStack(stack);
}
