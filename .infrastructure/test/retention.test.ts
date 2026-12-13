import assert from 'node:assert/strict';
import * as fs from 'node:fs';
import * as path from 'node:path';
import test from 'node:test';
import * as cdk from 'aws-cdk-lib';
import { Template } from 'aws-cdk-lib/assertions';
import { BibleVerseStack } from '../lib/bibleverse-stack.ts';

test('critical bucket, layer, and Lambda version resources retain on delete/replace', () => {
  const context = JSON.parse(
    fs.readFileSync(path.join(import.meta.dirname, '../cdk.json'), 'utf8'),
  ).context;
  const app = new cdk.App({ context });
  const stack = new BibleVerseStack(app, 'bible-verse-stack', {
    env: { account: '664759038511', region: 'us-east-1' },
  });
  const template = Template.fromStack(stack).toJSON();

  const versions = Object.keys(template.Resources).filter(
    (id) => template.Resources[id].Type === 'AWS::Lambda::Version',
  );
  assert.equal(versions.length, 2);

  const retainedIds = [
    'BibleVerseBucketF8938CE6',
    'BibleVerseBucketAutoDeleteObjectsCustomResource64B22329',
    'DeployBibleVerseAwsCliLayer2ED68A0E',
    ...versions,
  ];
  for (const id of retainedIds) {
    assert.equal(template.Resources[id].DeletionPolicy, 'Retain', `${id} DeletionPolicy`);
    assert.equal(template.Resources[id].UpdateReplacePolicy, 'Retain', `${id} UpdateReplacePolicy`);
  }
});
