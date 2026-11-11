// Structural/consistency checks, never a replacement for the official DBML parser/UI.
const fs = require('node:fs');
const path = require('node:path');
const cp = require('node:child_process');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '../..');
const source = fs.readFileSync(path.join(root, 'docs/database/sporthub.dbml'), 'utf8');
function mask(text) {
  let result = '', quote = '', comment = '';
  for (let i = 0; i < text.length; i++) {
    const c = text[i], next = text[i + 1];
    if (comment === '//') { result += c === '\n' ? '\n' : ' '; if (c === '\n') comment = ''; continue; }
    if (comment === '/*') { if (c === '*' && next === '/') { result += '  '; i++; comment = ''; } else result += c === '\n' ? '\n' : ' '; continue; }
    if (quote) { result += c === '\n' ? '\n' : ' '; if (c === '\\') { result += ' '; i++; } else if (c === quote) quote = ''; continue; }
    if (c === '/' && (next === '/' || next === '*')) { comment = '/' + next; result += '  '; i++; continue; }
    if (["'", '"', '`'].includes(c)) { quote = c; result += ' '; continue; }
    result += c;
  }
  assert.equal(quote, '', 'Unclosed DBML quote'); assert.notEqual(comment, '/*', 'Unclosed comment');
  return result;
}
function schema(text) {
  const clean = mask(text), tables = new Map(), refs = [];
  const stack = [];
  for (const c of clean) { if ('{['.includes(c)) stack.push(c); if ('}]'.includes(c)) assert.equal(stack.pop(), c === '}' ? '{' : '[', 'Unbalanced DBML delimiters'); }
  assert.equal(stack.length, 0);
  for (const m of clean.matchAll(/\bTable\s+(\w+)\s*\{/g)) {
    assert(!tables.has(m[1]), 'Duplicate table ' + m[1]); let end = m.index + m[0].length, depth = 1;
    for (; end < clean.length && depth; end++) depth += (clean[end] === '{') - (clean[end] === '}');
    const body = text.slice(m.index + m[0].length, end - 1), columns = new Map(); let level = 0;
    const lines = body.split(/\r?\n/), masked = mask(body).split(/\r?\n/);
    for (let i = 0; i < lines.length; i++) {
      const field = masked[i].match(/^\s*(\w+)\s+(\w+(?:\([^)]*\))?)/);
      if (!level && field && !['Note', 'indexes', 'checks'].includes(field[1])) {
        assert(!columns.has(field[1]), 'Duplicate column ' + m[1] + '.' + field[1]);
        columns.set(field[1], { type: field[2].toLowerCase(), line: lines[i].trim() });
        for (const ref of lines[i].matchAll(/\bref:\s*[?>-]+\s*([\w]+)\.([\w]+)/g)) refs.push([m[1], field[1], ref[1], ref[2]]);
      }
      for (const c of masked[i]) level += (c === '{') - (c === '}');
    }
    tables.set(m[1], { body, columns });
  }
  const names = new Set();
  for (const m of text.matchAll(/^Ref(?:\s+(\w+))?\s*:\s*(["\w.]+)\s*([?<>-]+)\s*(["\w.]+)/gm)) {
    if (m[1]) { assert(!names.has(m[1]), 'Duplicate Ref name'); names.add(m[1]); }
    const left = m[2].replaceAll('"', '').split('.'), right = m[4].replaceAll('"', '').split('.');
    refs.push(m[3].includes('<') ? [...right, ...left] : [...left, ...right]);
  }
  const keys = new Set();
  for (const [t, c, parent, key] of refs) {
    assert(tables.get(t)?.columns.has(c), 'Unknown Ref endpoint ' + t + '.' + c);
    assert(tables.get(parent)?.columns.has(key), 'Unknown parent endpoint ' + parent + '.' + key);
    const id = [t, c, parent, key].join('.'); assert(!keys.has(id), 'Duplicate Ref ' + id); keys.add(id);
  }
  return { tables, refs, keys };
}
const current = schema(source);
const additions = ['rank_seasons', 'user_season_rank_results'];
assert(additions.every(t => current.tables.has(t)));
assert(current.tables.get('matches').columns.has('rank_season_id'));
for (const [name, entity] of [['rank_seasons', 'RankSeason'], ['user_season_rank_results', 'UserSeasonRankResult']]) {
  const sql = fs.readFileSync(path.join(root, 'docs/database/migrations/20261111_rank_seasons.sql'), 'utf8');
  const block = sql.split('CREATE TABLE ' + name + ' (')[1].split(') ENGINE=InnoDB')[0];
  const columns = [...block.matchAll(/^\s+(\w+)\s+(BIGINT|INT|VARCHAR\(\d+\)|DATETIME\(6\)|DECIMAL\(3,2\))/gm)];
  assert.equal(columns.length, current.tables.get(name).columns.size, 'SQL/DBML column count ' + name);
  const java = fs.readFileSync(path.join(root, 'sporthub-api/src/main/java/com/sporthub/entity/' + entity + '.java'), 'utf8');
  for (const [, column, type] of columns) {
    assert.equal(current.tables.get(name).columns.get(column)?.type, type.toLowerCase(), 'SQL/DBML type ' + column);
    const field = column.replace(/_([a-z])/g, (_, c) => c.toUpperCase());
    assert(new RegExp('\\b' + field + '\\b').test(java) || new RegExp('name\\s*=\\s*"' + column + '"').test(java), 'No matching JPA attribute/join ' + field);
  }
}
// Phase 3B1: include the immutable replay receipt and nullable admission/ownership additions.
if (current.tables.has('rank_season_match_results')) {
  const sql = fs.readFileSync(path.join(root, 'docs/database/migrations/20261111_rank_seasons_match_integration.sql'), 'utf8');
  const body = sql.split('CREATE TABLE rank_season_match_results (')[1].split(') ENGINE=InnoDB')[0];
  const columns = [...body.matchAll(/^\s+(\w+)\s+(BIGINT|INT|JSON|DATETIME\(6\))/gm)];
  assert.equal(columns.length, 10);
  assert.equal(current.tables.get('rank_season_match_results').columns.size, 10);
  const java = fs.readFileSync(path.join(root, 'sporthub-api/src/main/java/com/sporthub/entity/RankSeasonMatchResult.java'), 'utf8');
  for (const [, name, type] of columns) {
    assert.equal(current.tables.get('rank_season_match_results').columns.get(name)?.type, type.toLowerCase());
    assert(new RegExp('name\\s*=\\s*"' + name + '"').test(java) || name === 'id');
  }
  assert.equal(current.tables.get('matches').columns.get('start_sport_id')?.type, 'bigint');
  assert.equal(current.tables.get('matches').columns.get('ranked_at_start')?.type, 'boolean');
  assert.equal(current.tables.get('user_sport_ranks').columns.get('rank_season_id')?.type, 'bigint');
}
const baselineFlag = process.argv.find(a => a.startsWith('--baseline='));
if (baselineFlag) {
  const previous = schema(cp.execFileSync('git', ['show', baselineFlag.slice(11) + ':docs/database/sporthub.dbml'], { cwd: root, encoding: 'utf8' }));
  for (const [name, value] of previous.tables) {
    if (additions.includes(name)) continue;
    for (const [column, definition] of value.columns) assert.deepEqual(current.tables.get(name)?.columns.get(column), definition, 'Existing column changed: ' + name + '.' + column);
  }
  for (const ref of previous.keys) assert(current.keys.has(ref), 'Existing Ref removed: ' + ref);
  console.log('BASELINE preserved: ' + previous.tables.size + ' tables, all old columns and ' + previous.refs.length + ' relationships.');
}
console.log('STRUCTURAL CHECK PASS: ' + current.tables.size + ' tables, ' + current.refs.length + ' relationships; Season SQL/DBML names/types match and JPA attributes/joins exist.');
let parserPath;
try { parserPath = require.resolve('@dbml/core', { paths: [path.join(root, 'sporthub-api/target/seasons-phase-12/dbml-tools'), root] }); } catch {}
if (parserPath) { const { Parser } = require(parserPath); new Parser().parse(source, 'dbmlv2'); console.log('OFFICIAL DBML PARSER PASS'); }
else { console.log('OFFICIAL PARSER BLOCKED: @dbml/core unavailable. Structural checks do not prove dbdiagram.io rendering.'); if (process.argv.includes('--require-official')) process.exitCode = 2; }
