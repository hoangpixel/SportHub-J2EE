package com.sporthub.service;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.regex.*;

/** Explicit JDBC audit tool, not an application bean. Never activates/resets a Season. */
public final class RankSeasonSchemaAudit {
    static final String TEST="sporthub_j2ee_testing", RESTORE="sporthub_j2ee_restore_verify";
    static final String BASE="SportHub rank seasons phase12 v1", ADOPTED=BASE+"; ADOPTED_EXISTING_SCHEMA";
    static final Path ROOT=Path.of("..").toAbsolutePath().normalize();
    static final Path OUT=ROOT.resolve(".audit-local/rank-seasons-phase25");
    static final Path V1=ROOT.resolve("docs/database/migrations/20261111_rank_seasons.sql");
    static final Path ADOPTION=ROOT.resolve("docs/database/migrations/20261111_rank_seasons_adopt.sql");
    static final ObjectMapper JSON=new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    public static class Table {
        public String name,engine,collation,rowFormat,options,comment,ddl,autoIncrement;
        public Map<String,Map<String,String>> columns=new TreeMap<>();
        public Map<String,List<Map<String,String>>> indexes=new TreeMap<>(),fks=new TreeMap<>();
        public Map<String,Map<String,String>> checks=new TreeMap<>();
    }
    public static class Snapshot {
        public String database,host,port,version,defaultCollation;
        public Map<String,Table> tables=new TreeMap<>();
    }
    public static class Report {
        public boolean compatible;
        public List<String> errors=new ArrayList<>(),variances=new ArrayList<>(),matches=new ArrayList<>();
        public Snapshot actual;
        public String migrationSha256,schemaAttestationSha256;
    }
    static String quote(String name){if(!name.matches("[A-Za-z0-9_]+"))throw new IllegalArgumentException("Unsafe identifier");return "`"+name+"`";}
    static List<Map<String,String>> rows(Connection c,String sql)throws SQLException {
        var result=new ArrayList<Map<String,String>>();
        try(var s=c.createStatement();var r=s.executeQuery(sql)){while(r.next()){var row=new TreeMap<String,String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)row.put(r.getMetaData().getColumnLabel(i).toLowerCase(Locale.ROOT),r.getString(i));result.add(row);}}
        return result;
    }
    static String value(Connection c,String sql)throws SQLException {try(var s=c.createStatement();var r=s.executeQuery(sql)){if(!r.next())throw new SQLException("No scalar result");return r.getString(1);}}
    static void assertDatabase(Connection c,String expected)throws SQLException {if(!expected.equals(value(c,"SELECT DATABASE()")))throw new IllegalStateException("Unexpected schema; refusing operation");}
    static Connection openSource()throws Exception{return new RankSeasonMysqlMigrationTest().open();}
    static Snapshot snapshot(Connection c)throws Exception {
        Snapshot snap=new Snapshot();snap.database=value(c,"SELECT DATABASE()");
        if(!List.of(TEST,RESTORE,"sporthub_j2ee_restore_verify_3b1").contains(snap.database))throw new IllegalStateException("Unauthorized schema");
        snap.host=value(c,"SELECT @@hostname");snap.port=value(c,"SELECT @@port");snap.version=value(c,"SELECT @@version");
        snap.defaultCollation=value(c,"SELECT default_collation_name FROM information_schema.schemata WHERE schema_name=DATABASE()");
        for(var r:rows(c,"SELECT table_name,engine,table_collation,row_format,create_options,table_comment,auto_increment FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' ORDER BY table_name")){
            var t=new Table();t.name=r.get("table_name");t.engine=r.get("engine");t.collation=r.get("table_collation");t.rowFormat=r.get("row_format");t.options=r.get("create_options");t.comment=r.get("table_comment");t.autoIncrement=r.get("auto_increment");
            try(var s=c.createStatement();var rs=s.executeQuery("SHOW CREATE TABLE "+quote(t.name))){rs.next();t.ddl=rs.getString(2);}snap.tables.put(t.name,t);
        }
        for(var r:rows(c,"SELECT table_name,column_name,ordinal_position,column_type,data_type,is_nullable,column_default,extra,character_maximum_length,numeric_precision,numeric_scale,datetime_precision,character_set_name,collation_name,generation_expression FROM information_schema.columns WHERE table_schema=DATABASE() ORDER BY table_name,ordinal_position"))
            if(snap.tables.containsKey(r.get("table_name")))snap.tables.get(r.get("table_name")).columns.put(r.get("column_name"),r);
        for(var r:rows(c,"SELECT table_name,index_name,non_unique,seq_in_index,column_name,collation,sub_part,index_type,is_visible,expression FROM information_schema.statistics WHERE table_schema=DATABASE() ORDER BY table_name,index_name,seq_in_index"))
            if(snap.tables.containsKey(r.get("table_name")))snap.tables.get(r.get("table_name")).indexes.computeIfAbsent(r.get("index_name"),k->new ArrayList<>()).add(r);
        for(var r:rows(c,"SELECT k.table_name,k.constraint_name,k.ordinal_position,k.column_name,IF(k.referenced_table_schema=DATABASE(),'SELF',k.referenced_table_schema) referenced_schema,k.referenced_table_name,k.referenced_column_name,r.delete_rule,r.update_rule FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.constraint_schema=k.constraint_schema AND r.constraint_name=k.constraint_name AND r.table_name=k.table_name WHERE k.table_schema=DATABASE() ORDER BY k.table_name,k.constraint_name,k.ordinal_position"))
            snap.tables.get(r.get("table_name")).fks.computeIfAbsent(r.get("constraint_name"),k->new ArrayList<>()).add(r);
        for(var r:rows(c,"SELECT t.table_name,t.constraint_name,t.enforced,c.check_clause FROM information_schema.table_constraints t JOIN information_schema.check_constraints c ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name WHERE t.constraint_schema=DATABASE() AND t.constraint_type='CHECK' ORDER BY t.table_name,t.constraint_name"))
            if(snap.tables.containsKey(r.get("table_name")))snap.tables.get(r.get("table_name")).checks.put(r.get("constraint_name"),r);
        return snap;
    }
    static String bracketBody(String text,int open) {
        int depth=0;char q=0;
        for(int i=open;i<text.length();i++){char ch=text.charAt(i);if(q!=0){if(ch=='\\')i++;else if(ch==q){if(i+1<text.length()&&text.charAt(i+1)==q)i++;else q=0;}continue;}if(ch=='\''||ch=='`'||ch=='"'){q=ch;continue;}if(ch=='(')depth++;else if(ch==')'&&--depth==0)return text.substring(open+1,i);}
        throw new IllegalArgumentException("Unbalanced SQL parentheses");
    }
    static void check(Report r,boolean ok,String label,String expected,Object actual){if(ok)r.matches.add(label+" MATCH");else r.errors.add(label+" expected="+expected+" actual="+actual);}
    static String action(String a){return "NO ACTION".equals(a)?"RESTRICT":a;}
    static String list(String text){return text.replace("`", "").replaceAll("\\s+", "").toLowerCase(Locale.ROOT);}
    static void index(Report report,Table table,String name,String columns,boolean unique) {
        var actual=table.indexes.get(name);String actualCols=actual==null?"<missing>":String.join(",",actual.stream().map(r->r.get("column_name")).toList());
        boolean valid=actual!=null&&actualCols.equals(columns)&&actual.stream().allMatch(r->Objects.equals(r.get("non_unique"),unique?"0":"1")&&"BTREE".equals(r.get("index_type"))&&"YES".equals(r.get("is_visible"))&&r.get("sub_part")==null&&r.get("expression")==null&&"A".equals(r.get("collation")));
        check(report,valid,table.name+" index "+name,columns+" unique="+unique,actual);
    }
    static void fk(Report report,Table table,String name,String child,String parent,String key) {
        var actual=table.fks.get(name);boolean valid=actual!=null&&actual.size()==1;
        if(valid){var row=actual.get(0);valid=Objects.equals(row.get("column_name"),child)&&Objects.equals(row.get("referenced_table_name"),parent)&&Objects.equals(row.get("referenced_column_name"),key)&&"SELF".equals(row.get("referenced_schema"))&&"RESTRICT".equals(action(row.get("delete_rule")))&&"RESTRICT".equals(action(row.get("update_rule")));if(valid&&("NO ACTION".equals(row.get("delete_rule"))||"NO ACTION".equals(row.get("update_rule"))))report.variances.add(table.name+" FK "+name+": NO ACTION is equivalent to RESTRICT for InnoDB; preserved");}
        check(report,valid,table.name+" FK "+name,child+" -> "+parent+"."+key+" RESTRICT/RESTRICT",actual);
    }
    static Report compare(Snapshot snap)throws Exception {
        var report=new Report();report.actual=snap;String sql=Files.readString(V1);report.migrationSha256=sha(Files.readAllBytes(V1));
        for(String name:List.of("rank_seasons","user_season_rank_results")){
            Table table=snap.tables.get(name);if(table==null){report.errors.add("Missing table "+name);continue;}
            int start=sql.indexOf("CREATE TABLE "+name+" (");if(start<0)throw new IllegalStateException("Canonical CREATE missing");String body=bracketBody(sql,sql.indexOf('(',start));
            check(report,"InnoDB".equals(table.engine),name+" engine","InnoDB",table.engine);
            check(report,Objects.equals(table.collation,snap.defaultCollation),name+" collation",snap.defaultCollation,table.collation);
            check(report,table.options==null||table.options.isEmpty(),name+" create options","empty",table.options);
            var columns=new LinkedHashMap<String,String>();var indexes=new HashSet<String>();var fks=new HashSet<String>();var checks=new HashSet<String>();
            for(String line:body.split("\\R")){
                line=line.trim();var col=Pattern.compile("^(\\w+) (BIGINT|INT|VARCHAR\\(\\d+\\)|DATETIME\\(6\\)|DECIMAL\\(3,2\\))",Pattern.CASE_INSENSITIVE).matcher(line);
                if(col.find()){
                    String field=col.group(1),type=col.group(2).toLowerCase(Locale.ROOT);columns.put(field,type);var actual=table.columns.get(field);if(actual==null){report.errors.add(name+" missing column "+field);continue;}
                    check(report,type.equals(actual.get("column_type")),name+"."+field+" type",type,actual.get("column_type"));
                    String nullable=line.contains("NOT NULL")?"NO":"YES";check(report,nullable.equals(actual.get("is_nullable")),name+"."+field+" nullable",nullable,actual.get("is_nullable"));
                    var def=Pattern.compile("\\bDEFAULT\\s+('(?:''|[^'])*'|[0-9.]+)").matcher(line);String expectedDefault=def.find()?def.group(1).replace("'", ""):null;
                    check(report,Objects.equals(expectedDefault,actual.get("column_default")),name+"."+field+" default",Objects.toString(expectedDefault,"<NULL>"),actual.get("column_default"));
                    String extra=line.contains("AUTO_INCREMENT")?"auto_increment":line.contains("GENERATED ALWAYS")?"VIRTUAL GENERATED":"";
                    check(report,extra.equals(actual.get("extra")),name+"."+field+" extra",extra,actual.get("extra"));
                    if(type.startsWith("varchar")){String length=type.replaceAll("\\D", "");check(report,length.equals(actual.get("character_maximum_length")),name+"."+field+" length",length,actual.get("character_maximum_length"));check(report,Objects.equals(table.collation,actual.get("collation_name")),name+"."+field+" character collation",table.collation,actual.get("collation_name"));}
                    if(type.startsWith("datetime"))check(report,"6".equals(actual.get("datetime_precision")),name+"."+field+" datetime precision","6",actual.get("datetime_precision"));
                    if(type.startsWith("decimal")){check(report,"3".equals(actual.get("numeric_precision"))&&"2".equals(actual.get("numeric_scale")),name+"."+field+" precision/scale","3/2",actual.get("numeric_precision")+"/"+actual.get("numeric_scale"));}
                    if(type.equals("bigint")||type.equals("int"))check(report,(type.equals("bigint")?"19":"10").equals(actual.get("numeric_precision"))&&"0".equals(actual.get("numeric_scale")),name+"."+field+" numeric precision",type.equals("bigint")?"19/0":"10/0",actual.get("numeric_precision")+"/"+actual.get("numeric_scale"));
                    if(line.contains("GENERATED ALWAYS")){String expression=bracketBody(line,line.indexOf('(',line.indexOf(" AS ")));check(report,SeasonSqlExpression.canonical(expression).equals(SeasonSqlExpression.canonical(actual.get("generation_expression"))),name+"."+field+" generated CASE",expression,actual.get("generation_expression"));}
                    if(line.contains("PRIMARY KEY")){indexes.add("PRIMARY");index(report,table,"PRIMARY",field,true);}
                    continue;
                }
                var unique=Pattern.compile("^CONSTRAINT (\\w+) UNIQUE\\(([^)]+)\\)").matcher(line);
                var regular=Pattern.compile("^INDEX (\\w+)\\(([^)]+)\\)").matcher(line);
                var foreign=Pattern.compile("^CONSTRAINT (\\w+) FOREIGN KEY\\(([^)]+)\\) REFERENCES (\\w+)\\(([^)]+)\\)").matcher(line);
                var ck=Pattern.compile("^CONSTRAINT (\\w+) CHECK\\(").matcher(line);
                if(unique.find()){indexes.add(unique.group(1));index(report,table,unique.group(1),list(unique.group(2)),true);}
                else if(regular.find()){indexes.add(regular.group(1));index(report,table,regular.group(1),list(regular.group(2)),false);}
                else if(foreign.find()){fks.add(foreign.group(1));fk(report,table,foreign.group(1),list(foreign.group(2)),foreign.group(3),list(foreign.group(4)));}
                else if(ck.find()){checks.add(ck.group(1));var actual=table.checks.get(ck.group(1));String expression=bracketBody(line,line.indexOf('(',ck.start()));boolean ok=actual!=null&&"YES".equals(actual.get("enforced"))&&SeasonSqlExpression.canonical(expression).equals(SeasonSqlExpression.canonical(actual.get("check_clause")));check(report,ok,name+" CHECK "+ck.group(1),expression,actual);}
            }
            check(report,columns.keySet().equals(table.columns.keySet()),name+" column set",columns.keySet().toString(),table.columns.keySet());
            var ordinal=table.columns.values().stream().sorted(Comparator.comparingInt(r->Integer.parseInt(r.get("ordinal_position")))).map(r->r.get("column_name")).toList();
            if(!new ArrayList<>(columns.keySet()).equals(ordinal))report.variances.add(name+": physical column order differs from v1 CREATE; named-column contract compatible; no reorder");
            check(report,indexes.equals(table.indexes.keySet()),name+" complete index set",indexes.toString(),table.indexes.keySet());
            check(report,fks.equals(table.fks.keySet()),name+" complete FK set",fks.toString(),table.fks.keySet());
            for(var entry:table.checks.entrySet())if(!checks.contains(entry.getKey())){
                String enumCheck=SeasonSqlExpression.canonical("status in ('UPCOMING','ACTIVE','CLOSING','CLOSED')");
                boolean duplicate=name.equals("rank_seasons")&&"YES".equals(entry.getValue().get("enforced"))&&enumCheck.equals(SeasonSqlExpression.canonical(entry.getValue().get("check_clause")));
                if(duplicate)report.variances.add(name+" extra CHECK "+entry.getKey()+": exactly the status predicate already implied by ck_rank_season_definition; preserved");
                else report.errors.add(name+" unknown extra CHECK "+entry.getKey());
            }
            if(!List.of("",BASE,ADOPTED).contains(table.comment))report.errors.add(name+" unknown origin comment "+table.comment);
            else if(table.comment.isEmpty())report.variances.add(name+" comment mismatch: unversioned existing schema; adoption required");
        }
        Table matches=snap.tables.get("matches");if(matches==null)report.errors.add("Missing matches table");else {
            var col=matches.columns.get("rank_season_id");check(report,col!=null&&"bigint".equals(col.get("column_type"))&&"YES".equals(col.get("is_nullable"))&&col.get("column_default")==null&&"".equals(col.get("extra")),"matches.rank_season_id","BIGINT NULL, no default/generated",col);
            index(report,matches,"idx_matches_rank_season","rank_season_id",false);fk(report,matches,"fk_match_rank_season","rank_season_id","rank_seasons","id");
            check(report,matches.fks.values().stream().flatMap(List::stream).filter(r->"rank_season_id".equals(r.get("column_name"))).count()==1,"Match Season FK count","1",matches.fks.keySet());
        }
        report.compatible=report.errors.isEmpty();return report;
    }
    static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    static String fileSha(Path path)throws Exception {var hash=MessageDigest.getInstance("SHA-256");try(var s=Files.newInputStream(path)){byte[] buf=new byte[65536];for(int n;(n=s.read(buf))>0;)hash.update(buf,0,n);}return HexFormat.of().formatHex(hash.digest());}
    static Object shape(Snapshot snap,boolean comments){var all=new TreeMap<String,Object>();for(var t:snap.tables.values()){var fields=new TreeMap<String,Object>();fields.put("engine",t.engine);fields.put("collation",t.collation);fields.put("rowFormat",t.rowFormat);fields.put("options",t.options);fields.put("columns",t.columns);fields.put("indexes",t.indexes);fields.put("fks",t.fks);fields.put("checks",t.checks);if(comments)fields.put("comment",t.comment);all.put(t.name,fields);}return all;}
    static String shapeSha(Snapshot snap,boolean comments)throws Exception{return sha(JSON.writeValueAsBytes(shape(snap,comments)));}
    static Map<String,Map<String,Object>> data(Connection c,Snapshot snap)throws Exception {
        var result=new TreeMap<String,Map<String,Object>>();for(String table:snap.tables.keySet()){
            var hashes=new ArrayList<String>();try(var s=c.createStatement();var r=s.executeQuery("SELECT * FROM "+quote(table))){while(r.next()){var bytes=new ByteArrayOutputStream();try(var fields=new DataOutputStream(bytes)){for(int i=1;i<=r.getMetaData().getColumnCount();i++){byte[] value=r.getBytes(i);fields.writeInt(value==null?-1:value.length);if(value!=null)fields.write(value);}}hashes.add(sha(bytes.toByteArray()));}}
            Collections.sort(hashes);result.put(table,Map.of("rows",hashes.size(),"sha256",sha(String.join("\n",hashes).getBytes(StandardCharsets.UTF_8))));
        }return result;
    }
    static String dataSha(Map<String,Map<String,Object>> data)throws Exception{return sha(JSON.writeValueAsBytes(data));}
    static String fingerprint(Connection c)throws Exception {
        String text=Files.readString(ADOPTION),begin="-- BEGIN SCHEMA FINGERPRINT",end="-- END SCHEMA FINGERPRINT";
        String query=text.substring(text.indexOf(begin)+begin.length(),text.indexOf(end)).trim();query=query.substring(0,query.length()-1).replace(" INTO @sporthub_actual_season_schema_sha256", "");
        String old=value(c,"SELECT @@session.group_concat_max_len");try(var s=c.createStatement()){s.execute("SET SESSION group_concat_max_len=1048576");try{return value(c,query);}finally{s.execute("SET SESSION group_concat_max_len="+Long.parseLong(old));}}
    }
    static void write(Path path,Object value)throws Exception {Files.createDirectories(path.getParent());JSON.writerWithDefaultPrettyPrinter().writeValue(path.toFile(),value);}
    static Report inspect(Connection c,Path directory,String suffix)throws Exception {
        var snap=snapshot(c);var report=compare(snap);report.schemaAttestationSha256=fingerprint(c);write(directory.resolve("metadata-"+suffix+".json"),report);
        var ddl=new StringBuilder("-- SHOW CREATE TABLE evidence; read-only, not a migration/import file.\n");for(String table:List.of("rank_seasons","user_season_rank_results","matches"))if(snap.tables.containsKey(table))ddl.append(snap.tables.get(table).ddl).append(";\n\n");Files.writeString(directory.resolve("show-create-"+suffix+".sql"),ddl);
        System.out.println("SCHEMA_AUDIT compatible="+report.compatible+" matches="+report.matches.size()+" variances="+report.variances.size()+" mismatches="+report.errors.size());for(String error:report.errors)System.out.println("MISMATCH "+error);return report;
    }
    public static void main(String[] args)throws Exception {try(var c=openSource()){c.setReadOnly(true);assertDatabase(c,TEST);var report=inspect(c,OUT,"before");write(OUT.resolve("source-data-before.json"),data(c,report.actual));if(!report.compatible)System.exit(2);}}
}
