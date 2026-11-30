// Run once. No Java or Android Studio required. Requires OpenSSL (included in Git for Windows).
import { randomBytes } from 'node:crypto';
import { existsSync, mkdirSync, writeFileSync, unlinkSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const folder = resolve(root, '.signing');
const store = resolve(folder, 'my-tracker-test.p12');
const passwordFile = resolve(folder, 'test-keystore-password.txt');
const key = resolve(folder, 'temporary-key.pem');
const certificate = resolve(folder, 'temporary-certificate.pem');
if ([store, passwordFile, key, certificate].some(existsSync)) {
  throw new Error('Signing material already exists. Reuse it; this script will not replace an installation identity.');
}
const bundled = 'C:/Program Files/Git/usr/bin/openssl.exe';
const openssl = process.env.OPENSSL_PATH || (existsSync(bundled) ? bundled : 'openssl');
const password = randomBytes(32).toString('base64url');
const signingEnv = { ...process.env, MY_TRACKER_SIGNING_PASSWORD: password };

function run(args) {
  const result = spawnSync(openssl, args, { env: signingEnv, encoding: 'utf8', windowsHide: true });
  if (result.error) throw new Error(`Could not start OpenSSL: ${result.error.message}`);
  if (result.status !== 0) throw new Error(`OpenSSL failed (exit ${result.status}). ${result.stderr}`);
}

run(['version']);
mkdirSync(folder, { recursive: true, mode: 0o700 });
// Retain the password even if a later command fails; never silently rotate an existing key.
writeFileSync(passwordFile, password, { flag: 'wx', mode: 0o600 });
try {
  run(['req', '-x509', '-newkey', 'rsa:2048', '-sha256', '-days', '10000',
    '-subj', '/CN=My Tracker Development/O=My Tracker/C=PH',
    '-passout', 'env:MY_TRACKER_SIGNING_PASSWORD', '-keyout', key, '-out', certificate]);
  run(['pkcs12', '-export', '-name', 'my-tracker-test', '-inkey', key, '-in', certificate,
    '-passin', 'env:MY_TRACKER_SIGNING_PASSWORD', '-passout', 'env:MY_TRACKER_SIGNING_PASSWORD', '-out', store]);
  run(['pkcs12', '-in', store, '-passin', 'env:MY_TRACKER_SIGNING_PASSWORD', '-info', '-noout']);
  console.log('Created and verified a persistent test signing key in .signing/.');
  console.log('No private key or password was printed. Back up the two remaining files securely.');
  console.log('See docs/cloud-build.md to configure the repository secrets.');
} finally {
  for (const temporary of [key, certificate]) {
    if (existsSync(temporary)) unlinkSync(temporary);
  }
}
