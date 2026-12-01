// Run only against the isolated instance initialized under target/round2/mysql-data.
// node scripts/test-hoang-migration.cjs [path-to-mysql.exe]
const fs = require('node:fs');
const path = require('node:path');
const cp = require('node:child_process');
const assert = require('node:assert/strict');
const apiRoot = path.resolve(__dirname, '..');
const mysql = process.argv[2] || 'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe';
const args = ['--no-defaults', '--protocol=TCP', '--host=127.0.0.1', '--port=23316', '--user=root', '--batch', '--raw', '--skip-column-names', '--connect-timeout=3'];
function query(sql, database, allowFailure = false) {
  const result = cp.spawnSync(mysql, [...args, ...(database ? [database] : [])], { input: sql, encoding: 'utf8', maxBuffer: 4 * 1024 * 1024 });
  if (result.error) throw result.error;
  if (!allowFailure && result.status !== 0) throw new Error(result.stderr.trim());
  return { status: result.status, stdout: result.stdout.trim(), stderr: result.stderr.trim() };
}
const normalizePath = value => value.replaceAll('\\', '/').replace(/\/+$/, '').toLowerCase();
assert.equal(normalizePath(query('SELECT @@datadir;').stdout), normalizePath(path.join(apiRoot, 'target/round2/mysql-data')),
  'Refusing writes: server is not the isolated round-2 test instance');
const migration = fs.readFileSync(path.resolve(apiRoot, '../docs/database/migrations/20261110_hoang_rank_match.sql'), 'utf8');
const fixture = fs.readFileSync(path.join(apiRoot, 'src/test/resources/db/hoang-rank-match-legacy.sql'), 'utf8');
const pairs = [
  ['team1_tournament_team_id', 'tournament_team1_id'], ['team2_tournament_team_id', 'tournament_team2_id'],
  ['result_entered_by', 'result_recorded_by'], ['result_entered_at', 'result_recorded_at'],
];
const canonical = text => pairs.reduce((value, [oldName, newName]) => value.replaceAll(oldName, newName), text);
const results = [];
const runId = Date.now();
let counter = 0;
function database(userType = 'BIGINT', schemaSql = fixture) {
  const name = `hoang_round2_${runId}_${++counter}`;
  query(`CREATE DATABASE ${name};`);
  query(schemaSql.replaceAll('__USER_ID_TYPE__', userType), name);
  return name;
}
const schema = db => query('SHOW CREATE TABLE matches;', db).stdout;
const data = db => query('SELECT * FROM matches ORDER BY id;', db).stdout;
function rejectedWithoutChanges(db) {
  const beforeSchema = schema(db), beforeData = data(db);
  const result = query(migration, db, true);
  assert.notEqual(result.status, 0, 'Migration must reject incompatible schema');
  assert.equal(schema(db), beforeSchema, 'Rejected preflight must not rename any Match columns');
  assert.equal(data(db), beforeData, 'Rejected preflight must not change Match data');
}
function test(name, action) {
  try { action(); results.push({ name, status: 'PASS' }); }
  catch (error) { results.push({ name, status: 'FAIL', error: error.message }); }
}
test('legacy data, Match foreign keys/indexes and new rank constraints survive', () => {
  const db = database(), beforeSchema = canonical(schema(db)), beforeData = data(db);
  query(migration, db);
  assert.equal(schema(db), beforeSchema);
  assert.equal(data(db), beforeData);
  query('INSERT INTO user_sport_ranks(user_id,sport_id) VALUES(1,1);', db);
  for (const sql of [
    'INSERT INTO user_sport_ranks(user_id,sport_id) VALUES(1,1);',
    'INSERT INTO user_sport_ranks(user_id,sport_id) VALUES(999,1);',
    'INSERT INTO user_sport_ranks(user_id,sport_id) VALUES(2,999);',
    'UPDATE matches SET tournament_team1_id=999 WHERE id=1000;',
  ]) assert.notEqual(query(sql, db, true).status, 0);
});
test('canonical rerun preserves existing rank and all Match data', () => {
  const db = database(); query(migration, db);
  query("INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses) VALUES(1,1,225,'SILVER',3,2,1);", db);
  const ranks = query('SELECT * FROM user_sport_ranks ORDER BY id;', db).stdout, beforeData = data(db), beforeSchema = schema(db);
  query(migration, db);
  assert.equal(query('SELECT * FROM user_sport_ranks ORDER BY id;', db).stdout, ranks);
  assert.equal(data(db), beforeData); assert.equal(schema(db), beforeSchema);
});
test('mixed legacy and canonical column pairs migrate without data loss', () => {
  const db = database(); query('ALTER TABLE matches RENAME COLUMN team1_tournament_team_id TO tournament_team1_id;', db);
  const beforeSchema = canonical(schema(db)), beforeData = data(db); query(migration, db);
  assert.equal(schema(db), beforeSchema); assert.equal(data(db), beforeData);
});
test('ambiguous fourth column pair fails before any earlier rename', () => {
  const db = database(); query('ALTER TABLE matches ADD COLUMN result_recorded_at DATETIME(6);', db);
  rejectedWithoutChanges(db);
});
test('INT parent IDs are rejected before any Match rename', () => {
  rejectedWithoutChanges(database('INT'));
});
test('existing rank table without uniqueness/FKs keeps its duplicate data and is rejected', () => {
  const db = database();
  query("CREATE TABLE user_sport_ranks(id BIGINT AUTO_INCREMENT PRIMARY KEY,user_id BIGINT NOT NULL,sport_id BIGINT NOT NULL,rating_points INT NOT NULL,rank_tier VARCHAR(30) NOT NULL,ranked_matches INT NOT NULL,wins INT NOT NULL,losses INT NOT NULL,draws INT NOT NULL,created_at DATETIME(6) NOT NULL,updated_at DATETIME(6)); INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws,created_at) VALUES(1,1,100,'BRONZE',1,1,0,0,'2026-11-01'),(1,1,200,'SILVER',1,1,0,0,'2026-11-01');", db);
  const beforeRanks = query('SELECT * FROM user_sport_ranks ORDER BY id;', db).stdout;
  rejectedWithoutChanges(db);
  assert.equal(query('SELECT * FROM user_sport_ranks ORDER BY id;', db).stdout, beforeRanks);
});
test('existing rank table missing leaderboard index is rejected without renaming Matches', () => {
  const db = database(); query(migration, db);
  query('ALTER TABLE user_sport_ranks ADD INDEX sport_only(sport_id), DROP INDEX idx_rank_leaderboard;', db);
  query('ALTER TABLE matches RENAME COLUMN result_recorded_at TO result_entered_at;', db);
  rejectedWithoutChanges(db);
});
test('rank creation remains transactional when the session default engine is MyISAM', () => {
  const db = database(); query('SET SESSION default_storage_engine=MyISAM;\n' + migration, db);
  assert.equal(query("SELECT engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='user_sport_ranks';", db).stdout, 'InnoDB');
});
const generatedSchema = path.join(apiRoot, 'target/round2/hibernate-schema.sql');
if (fs.existsSync(generatedSchema)) test('schema generated from current Hibernate entities is accepted without changes', () => {
  const db = database('BIGINT', fs.readFileSync(generatedSchema, 'utf8'));
  const beforeMatch = schema(db), beforeRanks = query('SHOW CREATE TABLE user_sport_ranks;', db).stdout;
  query(migration, db);
  assert.equal(schema(db), beforeMatch);
  assert.equal(query('SHOW CREATE TABLE user_sport_ranks;', db).stdout, beforeRanks);
});
const output = { serverVersion: query('SELECT VERSION();').stdout, results,
  passed: results.filter(r => r.status === 'PASS').length, failed: results.filter(r => r.status === 'FAIL').length };
fs.mkdirSync(path.join(apiRoot, 'target/round2'), { recursive: true });
fs.writeFileSync(path.join(apiRoot, 'target/round2/mysql-migration-results.json'), JSON.stringify(output, null, 2));
for (const result of results) process.stdout.write(`${result.status} ${result.name}${result.error ? ': ' + result.error : ''}\n`);
process.stdout.write(`Migration checks: ${output.passed} passed, ${output.failed} failed\n`);
process.exitCode = output.failed ? 1 : 0;
