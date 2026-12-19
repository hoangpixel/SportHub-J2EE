import test from 'node:test';
import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import { resolveSportImage } from './sport-image.mjs';

test('legacy seeded paths resolve to bundled artwork', () => {
  for (const sport of [
    'football',
    'badminton',
    'tennis',
    'basketball',
    'pickleball',
    'volleyball',
  ]) {
    const image = resolveSportImage('/images/sports/' + sport + '.png');
    assert.equal(image, '/images/logo_sport/' + sport + '.jpg');
    assert.ok(existsSync(new URL('../../public' + image, import.meta.url)));
  }
});

test('missing artwork stays absent rather than becoming a broken image or mock photo', () => {
  for (const value of [null, undefined, '', '  ', 42]) {
    assert.equal(resolveSportImage(value), null);
  }
});

test('uploaded URLs and other API image paths remain unchanged', () => {
  for (const source of [
    'https://storage.example/sports/football.png',
    '/uploads/custom.jpg',
    '/images/logo_sport/tennis.jpg',
    '/images/sports/new-sport.png',
  ]) {
    assert.equal(resolveSportImage(source), source);
  }
  assert.equal(resolveSportImage('  /uploads/custom.jpg  '), '/uploads/custom.jpg');
});
