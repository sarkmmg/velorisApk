import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const rulesText = fs.readFileSync(path.resolve('firestore.rules'), 'utf8');
const blueprint = JSON.parse(fs.readFileSync(path.resolve('firebase-blueprint.json'), 'utf8'));

test('firestore.rules enforces default-deny, owner-only PII isolation, verified access, and Dirty Dozen guards', () => {
  assert.match(rulesText, /rules_version\s*=\s*'2';/);
  assert.match(rulesText, /match \/\{document=\*\*\}\s*\{\s*allow read, write: if false;/);
  assert.match(rulesText, /allow get: if isVerifiedUser\(\) && isValidId\(userId\) && isOwner\(userId\);/);
  assert.match(rulesText, /allow list: if false;/);
  assert.match(rulesText, /request\.auth\.token\.email_verified == true/);
  assert.match(rulesText, /data\.email == request\.auth\.token\.email/);
  assert.match(rulesText, /data\.pairedCode\.matches\('\^\[A-Za-z0-9_\\\\-\]\{1,32\}\$'\)/);
  assert.match(rulesText, /list\.size\(\) <= 14/);
  assert.match(rulesText, /isValidId\(userId\)/);
  assert.match(rulesText, /isValidUserPreferences\(incoming\(\), userId\)/);
  assert.match(rulesText, /incoming\(\)\.uid == existing\(\)\.uid/);
  assert.match(rulesText, /incoming\(\)\.createdAt == existing\(\)\.createdAt/);
  assert.match(rulesText, /incoming\(\)\.updatedAt == request\.time/);
  assert.match(rulesText, /list\.hasOnly\(allowedQuickControlIds\(\)\)/);
  assert.match(rulesText, /url\.matches\('\^https:\/\/\[a-zA-Z0-9\.-]\+\(:?\[0-9\]\{1,5\}\)\?\(\/\.\*\)\?\$'\)/);
  assert.doesNotMatch(rulesText, /https\?:\/\//);
});

test('firebase-blueprint.json declares UserPreferences synchronized with firestore.rules', () => {
  const entity = blueprint.entities.UserPreferences;
  assert.ok(entity);
  assert.equal(entity.properties.email.maxLength, 254);
  assert.equal(entity.properties.displayName.maxLength, 120);
  assert.equal(entity.properties.serverBaseUrl.maxLength, 200);
  assert.equal(entity.properties.pairedCode.maxLength, 32);
  assert.ok(blueprint.firestore['/users/{userId}']);
});
