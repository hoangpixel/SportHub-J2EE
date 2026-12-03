import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';

const [backup, output, schema] = process.argv.slice(2);
if (!backup || !output || !/^sporthub_[a-z0-9_]{1,50}$/.test(schema ?? '')
    || resolve(backup) === resolve(output)) {
  throw new Error('Usage: node prepare-v24-import.mjs BASELINE PRIVATE_OUTPUT sporthub_schema');
}
const input = readFileSync(backup);
const sha = createHash('sha256').update(input).digest('hex');
if (sha !== '0702f49b794781cbd694a27834d2463797d5e8d201146dc4c69035afb62d01db') {
  throw new Error('Baseline SHA256 mismatch');
}

const sql = input.toString('utf8');
const definer = /DEFINER=`root`@`localhost`/g;
const tables = [...sql.matchAll(/^CREATE TABLE `([a-zA-Z0-9_]+)`/gm)].map(match => match[1]);
if ([...sql.matchAll(definer)].length !== 116 || tables.length !== 99
    || !tables.includes('flyway_schema_history') || new Set(tables).size !== 99) {
  throw new Error('Unexpected baseline objects');
}

// The approved dump is schema-neutral. Keep its data and Flyway history unchanged.
const restored = sql.replace(definer, 'DEFINER=`sporthub_definer`@`localhost`');
const fields = {
  TRIGGER_NAME: 'VARCHAR(64)', EVENT_OBJECT_TABLE: 'VARCHAR(64)', ACTION_TIMING: 'VARCHAR(6)',
  EVENT_MANIPULATION: 'VARCHAR(6)', ACTION_STATEMENT: 'LONGTEXT', ACTION_ORDER: 'INT',
  DEFINER: 'VARCHAR(288)', TRIGGER_SCHEMA: 'VARCHAR(64)',
};
const columns = Object.keys(fields);
const metadata = `
CREATE DEFINER=\`sporthub_definer\`@\`localhost\` FUNCTION sporthub_runtime_trigger_rows()
RETURNS LONGTEXT CHARACTER SET utf8mb4 READS SQL DATA SQL SECURITY DEFINER
RETURN (SELECT JSON_ARRAYAGG(JSON_OBJECT(${columns.map(name => `'${name}',${name}`).join(',')}))
FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA='${schema}');
GRANT EXECUTE ON FUNCTION ${schema}.sporthub_runtime_trigger_rows TO 'sporthub_definer'@'localhost';
CREATE DEFINER=\`sporthub_definer\`@\`localhost\` SQL SECURITY DEFINER VIEW sporthub_runtime_trigger_metadata AS
SELECT ${columns.map(name => 'j.'+name).join(',')}
FROM JSON_TABLE(sporthub_runtime_trigger_rows(),'$[*]' COLUMNS (${columns.map(name =>
  `${name} ${fields[name]}${fields[name] === 'INT' ? '' : ' CHARACTER SET utf8mb4'} PATH '$.${name}' ERROR ON EMPTY ERROR ON ERROR`).join(',')})) j;
`;
const escapedSchema = schema.replaceAll('_', '\\_');
const selectGrant = `GRANT SELECT, SHOW VIEW ON \`${escapedSchema}\`.* TO 'sporthub_app'@'%';\n`;
const writerGrants = tables.filter(table => table !== 'flyway_schema_history').map(table =>
  `GRANT ${table === 'team_membership_audits' ? 'INSERT' : 'INSERT, UPDATE, DELETE'} ON \`${schema}\`.\`${table}\` TO 'sporthub_app'@'%';`).join('\n');

// Create new files only, with owner-only access at creation on Unix.
writeFileSync(output, restored + metadata, { flag: 'wx', mode: 0o600 });
writeFileSync(output + '.grants.sql', selectGrant + "GRANT SHOW_ROUTINE ON *.* TO 'sporthub_app'@'%';\n" + writerGrants + '\n', { flag: 'wx', mode: 0o600 });
process.stdout.write('Prepared private V24 import with 116 definer replacements and one metadata view.\n');
