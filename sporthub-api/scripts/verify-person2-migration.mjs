import assert from 'node:assert/strict';
import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = fileURLToPath(new URL('..', import.meta.url));
const localEnvironment = {};
const environmentFile = path.join(root, '.env');
if (existsSync(environmentFile)) {
    for (const line of readFileSync(environmentFile, 'utf8').split(/\r?\n/)) {
        const match = line.match(/^\s*([A-Z_]+)\s*=\s*(.*?)\s*$/);
        if (match) localEnvironment[match[1]] = match[2].replace(/^(['"])(.*)\1$/, '$2');
    }
}
const settings = { ...localEnvironment, ...process.env };
const sourceUrl = new URL((settings.DB_URL || 'jdbc:mysql://localhost:3306/sporthub_j2ee').replace(/^jdbc:/, ''));
const sourceSchema = settings.P2_SCHEMA_SOURCE || sourceUrl.pathname.slice(1);
assert.match(sourceSchema, /^[a-zA-Z0-9_]+$/);
const mysql = settings.MYSQL_CLI || 'mysql.exe';
const args = ['--host', sourceUrl.hostname, '--port', sourceUrl.port || '3306',
    '--user', settings.DB_USERNAME || 'root', '--batch', '--skip-column-names', '--default-character-set=utf8mb4'];
const migration = readFileSync(path.join(root, '../docs/database/person2-catalog-20261120.sql'), 'utf8');
const stamp = new Date().toISOString().slice(0, 10).replaceAll('-', '') + '_' + randomBytes(4).toString('hex');
const results = [];
function execute(sql, schema, expectedError) {
    const result = spawnSync(mysql, [...args, ...(schema ? ['--database', schema] : [])], {
        input: sql, encoding: 'utf8', maxBuffer: 8 * 1024 * 1024,
        env: { ...process.env, MYSQL_PWD: settings.DB_PASSWORD || '' }
    });
    if (result.error) throw result.error;
    if (expectedError) {
        assert.notEqual(result.status, 0, 'Unsafe migration must fail');
        assert.match(result.stderr, expectedError);
    } else {
        assert.equal(result.status, 0, result.stderr);
    }
    return result.stdout.replaceAll('\r\n', '\n').trim();
}
function database(label) {
    const schema = 'sporthub_p2_test_' + stamp + '_' + label;
    execute('CREATE DATABASE ' + schema + ' CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;');
    return schema;
}
function complete(label) {
    results.push(label);
    console.log('PASS ' + label);
}
const fresh = database('fresh');
const tables = execute("SELECT table_name FROM information_schema.tables WHERE table_schema='" + sourceSchema + "' AND table_type='BASE TABLE'").split('\n');
const owned = new Set(['venues', 'courts', 'court_schedules', 'time_slots', 'court_prices']);
for (const table of tables) {
    assert.match(table, /^[a-zA-Z0-9_]+$/);
    if (!owned.has(table)) execute('CREATE TABLE ' + fresh + '.' + table + ' LIKE ' + sourceSchema + '.' + table);
}
execute(migration, fresh);
assert.equal(execute("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('venues','courts','court_schedules','time_slots','court_prices') AND engine='InnoDB'", fresh), '5');
assert.equal(execute("SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name IN ('venues','courts','court_schedules','court_prices')", fresh), '6');
assert.equal(execute('SELECT COUNT(*) FROM time_slots', fresh), '0');
complete('fresh migration: 5 InnoDB tables, 6 foreign keys, no fabricated slots');
execute(migration, fresh);
assert.equal(execute("SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=DATABASE() AND routine_name LIKE 'p2_catalog_20261120_%'", fresh), '0');
complete('successful rerun is idempotent and removes its own helper routines');

const legacy = database('legacy');
execute("CREATE TABLE users(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE sports(id BIGINT PRIMARY KEY) ENGINE=InnoDB;" +
    "CREATE TABLE venues(id BIGINT AUTO_INCREMENT PRIMARY KEY,owner_id BIGINT NOT NULL,name VARCHAR(200) NOT NULL,address VARCHAR(500) NOT NULL,description VARCHAR(1000)) ENGINE=InnoDB;" +
    "CREATE TABLE courts(id BIGINT AUTO_INCREMENT PRIMARY KEY,venue_id BIGINT NOT NULL,sport_id BIGINT NOT NULL,name VARCHAR(100) NOT NULL,description VARCHAR(500),price_per_hour DECIMAL(12,2) NOT NULL) ENGINE=InnoDB;" +
    "CREATE TABLE court_schedules(id BIGINT AUTO_INCREMENT PRIMARY KEY,court_id BIGINT NOT NULL,day_of_week INT NOT NULL,open_time TIME(6) NOT NULL,close_time TIME(6) NOT NULL,available BIT(1) NOT NULL) ENGINE=InnoDB;" +
    "CREATE TABLE time_slots(id BIGINT AUTO_INCREMENT PRIMARY KEY,start_time TIME(6) NOT NULL,end_time TIME(6) NOT NULL) ENGINE=InnoDB;" +
    "CREATE TABLE court_prices(id BIGINT AUTO_INCREMENT PRIMARY KEY,court_id BIGINT NOT NULL,time_slot_id BIGINT NOT NULL,price DECIMAL(12,2) NOT NULL) ENGINE=InnoDB;" +
    "INSERT INTO users VALUES(1); INSERT INTO sports VALUES(1); INSERT INTO venues VALUES(10,1,'Original venue',REPEAT('a',400),'Original venue description');" +
    "INSERT INTO courts VALUES(20,10,1,'Original court','Original court description',125000.50);" +
    "INSERT INTO court_schedules VALUES(30,20,1,'06:00','22:00',FALSE);" +
    "INSERT INTO time_slots VALUES(40,'08:00','09:00'); INSERT INTO court_prices VALUES(50,20,40,99000.25);", legacy);
const snapshotSql = "SELECT id,owner_id,name,address,description FROM venues; SELECT id,venue_id,sport_id,name,description,price_per_hour FROM courts; SELECT id,court_id,day_of_week,open_time,close_time,available+0 FROM court_schedules; SELECT id,start_time,end_time FROM time_slots; SELECT id,court_id,time_slot_id,price FROM court_prices;";
const before = execute(snapshotSql, legacy);
execute(migration, legacy);
assert.equal(execute(snapshotSql, legacy), before);
assert.equal(execute('SELECT is_active+0,available+0 FROM court_schedules', legacy), '0\t0');
assert.equal(execute("SELECT character_maximum_length FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='courts' AND column_name='name'", legacy), '150');
assert.equal(execute("SELECT character_maximum_length FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='venues' AND column_name='address'", legacy), '500');
assert.equal(execute("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name IN ('courts','venues') AND column_name='description' AND data_type='text'", legacy), '2');
execute(migration, legacy);
assert.equal(execute(snapshotSql, legacy), before);
complete('legacy migration and rerun preserve IDs, references, text, money and inactive schedule');

const duplicates = database('duplicates');
execute('CREATE TABLE users(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE sports(id BIGINT PRIMARY KEY) ENGINE=InnoDB;', duplicates);
execute(migration, duplicates);
execute("ALTER TABLE time_slots DROP INDEX uk_time_slots_start_end; INSERT INTO time_slots(start_time,end_time) VALUES('08:00','09:00'),('08:00','09:00');", duplicates);
execute(migration, duplicates, /Duplicate time-slot ranges/);
assert.equal(execute('SELECT COUNT(*) FROM time_slots', duplicates), '2');
complete('duplicate slots are rejected, never merged or deleted');

const duplicateDays = database('days');
execute('CREATE TABLE users(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE sports(id BIGINT PRIMARY KEY) ENGINE=InnoDB;', duplicateDays);
execute(migration, duplicateDays);
execute("INSERT INTO users VALUES(1); INSERT INTO sports VALUES(1); INSERT INTO venues(id,owner_id,name,address) VALUES(1,1,'V','A'); INSERT INTO courts(id,venue_id,sport_id,name,price_per_hour) VALUES(1,1,1,'C',10); ALTER TABLE court_schedules ADD INDEX test_court_fk(court_id); ALTER TABLE court_schedules DROP INDEX uk_court_schedules_court_day; INSERT INTO court_schedules(court_id,day_of_week,open_time,close_time,available) VALUES(1,1,'06:00','22:00',TRUE),(1,1,'06:00','22:00',FALSE);", duplicateDays);
execute(migration, duplicateDays, /Duplicate court\/day schedules/);
assert.equal(execute('SELECT COUNT(*) FROM court_schedules', duplicateDays), '2');
complete('duplicate schedules are rejected without deleting either configuration');

const orphan = database('orphan');
execute("CREATE TABLE users(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE sports(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE venues(id BIGINT AUTO_INCREMENT PRIMARY KEY,owner_id BIGINT NOT NULL,name VARCHAR(200) NOT NULL,address VARCHAR(255) NOT NULL) ENGINE=InnoDB; INSERT INTO venues(owner_id,name,address) VALUES(999,'Unassigned','Address');", orphan);
execute(migration, orphan, /foreign key constraint fails/i);
assert.equal(execute('SELECT owner_id FROM venues', orphan), '999');
complete('orphan references are rejected, never reassigned or deleted');

const incomplete = database('incomplete');
execute("CREATE TABLE users(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE sports(id BIGINT PRIMARY KEY) ENGINE=InnoDB; CREATE TABLE courts(id BIGINT AUTO_INCREMENT PRIMARY KEY,name VARCHAR(150)); INSERT INTO courts(name) VALUES('Unconfigured');", incomplete);
execute(migration, incomplete, /Manual backfill required/);
assert.equal(execute("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='courts' AND column_name='venue_id'", incomplete), '0');
assert.equal(execute('SELECT name FROM courts', incomplete), 'Unconfigured');
complete('missing required data fails safely instead of inventing owners or prices');

const missingParents = database('parents');
execute(migration, missingParents, /Prerequisite users and sports/);
assert.equal(execute("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", missingParents), '0');
complete('missing prerequisite tables stop migration before catalog table creation');
const report = { server: execute('SELECT VERSION()'), freshSchema: fresh, legacySchema: legacy,
    retainedSchemas: [fresh, legacy, duplicates, duplicateDays, orphan, incomplete, missingParents], results };
mkdirSync(path.join(root, 'target'), { recursive: true });
writeFileSync(path.join(root, 'target/person2-migration-verification.json'), JSON.stringify(report, null, 2) + '\n');
console.log('All ' + results.length + ' migration checks passed. Test schemas retained; source database data untouched.');
console.log('Projection Hibernate validate schema: ' + fresh);
