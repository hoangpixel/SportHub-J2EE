package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TournamentCurrentMysqlSupport.require;
import java.util.*;
import java.util.function.Function;
import java.util.regex.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;

/** Independent installed-metadata comparison derived from exact current sources, not runtime flags. */
final class TournamentCurrentMysqlMetadata {
    record Col(String type,boolean nullable,boolean identity,boolean virtual){}
    record Key(String name,List<String> columns,boolean unique){}
    record Fk(String name,List<String> columns,String parent,List<String> parentColumns){}
    static final class Table {
        final String name;final boolean exact;String body="";final Map<String,Col> columns=new LinkedHashMap<>();
        final Map<String,Key> keys=new LinkedHashMap<>();final Map<String,Fk> fks=new LinkedHashMap<>();final Map<String,String> checks=new LinkedHashMap<>();
        Table(String n,boolean exact){name=n;this.exact=exact;}
    }
    record Trigger(String name,String event,String table,String follows,String body){}
    record Model(Map<String,Table> tables,List<Trigger> triggers){}
    static Model model(SortedMap<String,byte[]> sources){
        var tables=new LinkedHashMap<String,Table>();var triggers=new ArrayList<Trigger>();
        for(var source:sources.entrySet()){
            if(Integer.parseInt(source.getKey().substring(1,source.getKey().indexOf('_')))<5)continue;
            String sql=new String(source.getValue(),java.nio.charset.StandardCharsets.UTF_8);
            var create=Pattern.compile("(?s)CREATE TABLE (\\w+) \\((.*?)\\) ENGINE=InnoDB").matcher(sql);
            while(create.find()){var t=new Table(create.group(1),true);t.body=create.group(2);require(tables.put(t.name,t)==null,"DUPLICATE_SOURCE_TABLE");}
            var alter=Pattern.compile("(?s)ALTER TABLE (\\w+) (.*?);").matcher(sql);
            while(alter.find()){var t=tables.computeIfAbsent(alter.group(1),n->new Table(n,false));t.body+="\n"+alter.group(2).replace("ADD COLUMN ","");}
            var trig=Pattern.compile("(?s)CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:FOLLOWS (\\w+)\\s*)?(BEGIN.*?)END\\$\\$").matcher(sql);
            while(trig.find())triggers.add(new Trigger(trig.group(1),trig.group(2),trig.group(3),trig.group(4),trig.group(5)+"END"));
        }
        String core=new String(sources.get("V1__core_schema.sql"),java.nio.charset.StandardCharsets.UTF_8).replace(String.valueOf((char)96),"");
        for(var t:tables.values()){
            var fields=Pattern.compile("(?m)^    (\\w+) (BIGINT|INT|BOOLEAN|VARCHAR\\(\\d+\\)|CHAR\\(\\d+\\)|DATETIME\\(6\\)|DECIMAL\\(\\d+,\\d+\\)|JSON) ([^\n]*)").matcher(t.body);
            while(fields.find()){String tail=fields.group(3);t.columns.put(fields.group(1),new Col(fields.group(2),!tail.contains("NOT NULL"),tail.contains("AUTO_INCREMENT"),tail.contains("GENERATED ALWAYS")));if(tail.contains("PRIMARY KEY"))t.keys.put("PRIMARY",new Key("PRIMARY",List.of(fields.group(1)),true));}
            var keys=Pattern.compile("(?:CONSTRAINT (\\w+) UNIQUE|PRIMARY KEY|INDEX (\\w+)) \\(([^)]+)\\)").matcher(t.body);
            while(keys.find()){String name=keys.group(1)!=null?keys.group(1):keys.group(2)!=null?keys.group(2):"PRIMARY";t.keys.put(name,new Key(name,names(keys.group(3)),keys.group(2)==null));}
            if(!t.exact){
                var parent=Pattern.compile("(?s)CREATE TABLE "+t.name+" \\((.*?)\\) ENGINE=InnoDB").matcher(core);require(parent.find(),"BASE_PARENT_TABLE_MISSING");
                for(var key:t.keys.values())for(String col:key.columns())if(!t.columns.containsKey(col)){
                    var field=Pattern.compile("(?m)^  "+col+" (bigint)([^\n]*)").matcher(parent.group(1));require(field.find(),"BASE_PARENT_TYPE_MISSING");t.columns.put(col,new Col("BIGINT",!field.group(2).contains("NOT NULL"),field.group(2).contains("AUTO_INCREMENT"),false));
                }
            }
            var fks=Pattern.compile("CONSTRAINT (\\w+) FOREIGN KEY \\(([^)]+)\\)\\s+REFERENCES (\\w+)\\(([^)]+)\\)\\s+ON UPDATE RESTRICT ON DELETE RESTRICT").matcher(t.body);
            while(fks.find())t.fks.put(fks.group(1),new Fk(fks.group(1),names(fks.group(2)),fks.group(3),names(fks.group(4))));
            var checks=Pattern.compile("CONSTRAINT (\\w+) CHECK\\s*\\(").matcher(t.body);while(checks.find())t.checks.put(checks.group(1),expression(t.body,checks.end()-1));
        }
        return new Model(tables,List.copyOf(triggers));
    }
    static void verify(DataSource ds,SortedMap<String,byte[]> sources){verify(new JdbcTemplate(ds)::queryForList,model(sources));}
    static void verify(Function<String,List<Map<String,Object>>> query,Model model){
        var tables=query.apply("SELECT TABLE_NAME,ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()");
        var columns=query.apply("SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,DATETIME_PRECISION,EXTRA,COLLATION_NAME,GENERATION_EXPRESSION FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()");
        var indexes=query.apply("SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SEQ_IN_INDEX,NON_UNIQUE,SUB_PART,EXPRESSION,INDEX_TYPE,IS_VISIBLE FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        var fks=query.apply("SELECT k.TABLE_NAME,k.CONSTRAINT_NAME,k.COLUMN_NAME,k.ORDINAL_POSITION,k.REFERENCED_TABLE_SCHEMA,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.TABLE_NAME=k.TABLE_NAME AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() ORDER BY k.ORDINAL_POSITION");
        var checks=query.apply("SELECT t.TABLE_NAME,t.CONSTRAINT_NAME,t.ENFORCED,c.CHECK_CLAUSE FROM information_schema.TABLE_CONSTRAINTS t JOIN information_schema.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA=t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME=t.CONSTRAINT_NAME WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.CONSTRAINT_TYPE='CHECK'");
        for(var t:model.tables().values()){
            var table=one(tables,"TABLE_NAME",t.name);require("InnoDB".equals(text(table,"ENGINE"))&&"utf8mb4_0900_ai_ci".equals(text(table,"TABLE_COLLATION")),"TABLE_STORAGE_MISMATCH");
            if(t.exact)require(select(columns,"TABLE_NAME",t.name).size()==t.columns.size(),"COLUMN_INVENTORY_MISMATCH");
            for(var e:t.columns.entrySet()){
                var col=one(select(columns,"TABLE_NAME",t.name),"COLUMN_NAME",e.getKey());var expected=e.getValue();String type=text(col,"COLUMN_TYPE").toUpperCase(Locale.ROOT);
                require((expected.type().equals("BOOLEAN")?Set.of("TINYINT","TINYINT(1)").contains(type):expected.type().equals(type))
                    &&(expected.nullable()?"YES":"NO").equals(text(col,"IS_NULLABLE"))&&text(col,"EXTRA").contains("auto_increment")==expected.identity(),"COLUMN_TYPE_MISMATCH");
                if(expected.type().equals("DATETIME(6)"))require(number(col,"DATETIME_PRECISION")==6,"UTC_PRECISION_MISMATCH");
                if(expected.virtual())require(text(col,"EXTRA").toUpperCase(Locale.ROOT).contains("VIRTUAL GENERATED")
                    &&expr(text(col,"GENERATION_EXPRESSION")).equals(expr("CASE WHEN status IN ('ACTIVE','CLOSING') THEN sport_id ELSE NULL END")),"GENERATED_OCCUPANCY_MISMATCH");
                if(t.name.endsWith("audits")&&(e.getKey().equals("command_id")||e.getKey().equals("command_fingerprint")))require("ascii_bin".equals(text(col,"COLLATION_NAME")),"COMMAND_COLLATION_MISMATCH");
            }
            for(var key:t.keys.values()){
                var actual=select(select(indexes,"TABLE_NAME",t.name),"INDEX_NAME",key.name());require(actual.stream().map(r->text(r,"COLUMN_NAME")).toList().equals(key.columns()),"INDEX_COLUMNS_MISMATCH");
                for(int i=0;i<actual.size();i++){var row=actual.get(i);require(number(row,"SEQ_IN_INDEX")==i+1&&number(row,"NON_UNIQUE")== (key.unique()?0:1)
                    &&value(row,"SUB_PART")==null&&value(row,"EXPRESSION")==null&&"BTREE".equals(text(row,"INDEX_TYPE"))&&"YES".equals(text(row,"IS_VISIBLE")),"INDEX_SHAPE_MISMATCH");}
            }
            if(t.exact)require(select(indexes,"TABLE_NAME",t.name).stream().filter(r->number(r,"NON_UNIQUE")==0).map(r->text(r,"INDEX_NAME")).distinct().count()==t.keys.values().stream().filter(Key::unique).count(),"UNIQUE_INVENTORY_MISMATCH");
            for(var fk:t.fks.values()){
                var actual=select(select(fks,"TABLE_NAME",t.name),"CONSTRAINT_NAME",fk.name());require(actual.size()==fk.columns().size(),"FK_SIZE_MISMATCH");
                for(int i=0;i<actual.size();i++){var row=actual.get(i);require(fk.columns().get(i).equals(text(row,"COLUMN_NAME"))&&fk.parentColumns().get(i).equals(text(row,"REFERENCED_COLUMN_NAME"))
                    &&fk.parent().equals(text(row,"REFERENCED_TABLE_NAME"))&&TournamentCurrentMysqlSupport.SCHEMA.equals(text(row,"REFERENCED_TABLE_SCHEMA"))
                    &&"RESTRICT".equals(text(row,"UPDATE_RULE"))&&"RESTRICT".equals(text(row,"DELETE_RULE")),"COMPOSITE_FK_MISMATCH");}
            }
            if(t.exact)require(select(fks,"TABLE_NAME",t.name).size()==t.fks.values().stream().mapToInt(f->f.columns().size()).sum(),"FK_INVENTORY_MISMATCH");
            for(var check:t.checks.entrySet()){
                var actual=one(select(checks,"TABLE_NAME",t.name),"CONSTRAINT_NAME",check.getKey());require("YES".equals(text(actual,"ENFORCED"))&&expr(check.getValue()).equals(expr(text(actual,"CHECK_CLAUSE"))),"CHECK_EXPRESSION_MISMATCH");
            }
            if(t.exact)require(select(checks,"TABLE_NAME",t.name).size()==t.checks.size(),"CHECK_INVENTORY_MISMATCH");
        }
        var triggers=query.apply("SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_TIMING,EVENT_MANIPULATION,ACTION_ORDER,ACTION_STATEMENT,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()");
        require(triggers.size()==model.triggers().size()&&triggers.size()==17,"TRIGGER_INVENTORY_MISMATCH");
        for(var trigger:model.triggers()){
            var row=one(triggers,"TRIGGER_NAME",trigger.name());require(trigger.table().equals(text(row,"EVENT_OBJECT_TABLE"))&&trigger.event().equals(text(row,"EVENT_MANIPULATION"))
                &&"BEFORE".equals(text(row,"ACTION_TIMING"))&&"tc_tr_migrator@%".equals(text(row,"DEFINER"))&&body(trigger.body()).equals(body(text(row,"ACTION_STATEMENT"))),"TRIGGER_DEFINITION_MISMATCH");
            if(trigger.follows()!=null)require(number(row,"ACTION_ORDER")==number(one(triggers,"TRIGGER_NAME",trigger.follows()),"ACTION_ORDER")+1,"TRIGGER_ORDER_MISMATCH");
        }
    }
    static List<String> names(String text){return Arrays.stream(text.split(",")).map(String::strip).toList();}
    static String expression(String sql,int start){int depth=0;boolean quote=false;for(int i=start;i<sql.length();i++){char c=sql.charAt(i);if(c=='\'')quote=!quote;if(!quote){if(c=='(')depth++;if(c==')'&&--depth==0)return sql.substring(start+1,i);}}throw new IllegalStateException("UNCLOSED_SOURCE_EXPRESSION");}
    static Object value(Map<String,Object> row,String key){for(var entry:row.entrySet())if(entry.getKey().equalsIgnoreCase(key))return entry.getValue();return null;}
    static String text(Map<String,Object> row,String key){return String.valueOf(value(row,key));}
    static long number(Map<String,Object> row,String key){return ((Number)value(row,key)).longValue();}
    static List<Map<String,Object>> select(List<Map<String,Object>> rows,String key,String expected){return rows.stream().filter(r->expected.equals(text(r,key))).toList();}
    static Map<String,Object> one(List<Map<String,Object>> rows,String key,String expected){var matches=select(rows,key,expected);require(matches.size()==1,"METADATA_MISSING_OR_AMBIGUOUS");return matches.getFirst();}
    static String syntax(String sql){
        sql=sql.replace(String.valueOf((char)96),"");
        var literal=Pattern.compile("'(?:''|[^'])*'|(?i)_[a-z0-9]+(?=')").matcher(sql);sql=literal.replaceAll(m->Matcher.quoteReplacement(m.group().startsWith("_")?"":m.group()));
        var cast=Pattern.compile("'(?:''|[^'])*'|(?i)cast\\(\\s*([a-z_][\\w.]*)\\s+as\\s+char\\s+charset\\s+binary\\s*\\)").matcher(sql);
        return cast.replaceAll(m->Matcher.quoteReplacement(m.group(1)==null?m.group():"BINARY "+m.group(1)));
    }
    static String body(String sql){String clean=syntax(sql).replaceAll("(?m)--[^\r\n]*","");var out=new StringBuilder();boolean quote=false;for(char c:clean.toCharArray()){if(c=='\'')quote=!quote;if(quote||c=='\'')out.append(c);else if(!Character.isWhitespace(c))out.append(Character.toLowerCase(c));}return out.toString();}
    static String expr(String sql){return new Expr(syntax(sql)).parse();}
    static final class Expr {
        final List<String> tokens=new ArrayList<>();int index;
        Expr(String sql){var m=Pattern.compile("\\s+|'(?:''|[^'])*'|[a-zA-Z_][a-zA-Z_0-9.]*|[0-9]+(?:\\.[0-9]+)?|<>|>=|<=|[(),=<>+*/-]").matcher(sql);int end=0;while(m.find()){require(m.start()==end,"UNSUPPORTED_METADATA_TOKEN");end=m.end();String s=m.group();if(!s.isBlank())tokens.add(s.startsWith("'")?s:s.toLowerCase(Locale.ROOT));}require(end==sql.length(),"UNSUPPORTED_METADATA_SUFFIX");}
        String peek(){return index<tokens.size()?tokens.get(index):"";}boolean take(String s){if(peek().equals(s)){index++;return true;}return false;}void need(String s){require(take(s),"MALFORMED_METADATA_EXPRESSION");}
        String parse(){String s=read(0);require(index==tokens.size(),"EXTRA_METADATA_TOKENS");return s;}
        String read(int min){String left=prefix();while(true){String op=peek();int p=switch(op){case "or"->1;case "and"->2;case "=","<>",">",">=","<","<=","in","is"->3;case "+","-"->4;case "*","/"->5;default->-1;};if(p<min)break;index++;if(op.equals("in")){need("(");var args=new ArrayList<String>();do{args.add(read(0));}while(take(","));need(")");left="in("+left+","+String.join(",",args)+")";}else if(op.equals("is")){boolean not=take("not");need("null");left="is"+(not?"not":"")+"null("+left+")";}else left=op+"("+left+","+read(p+1)+")";}return left;}
        String prefix(){if(take("(")){String s=read(0);need(")");return s;}if(take("not"))return "not("+read(3)+")";if(take("binary"))return "binary("+prefix()+")";
            if(take("case")){var branches=new ArrayList<String>();while(take("when")){String condition=read(0);need("then");branches.add(condition+"->"+read(0));}need("else");String fallback=read(0);need("end");return "case("+String.join(",",branches)+",else="+fallback+")";}
            require(index<tokens.size(),"MISSING_METADATA_OPERAND");String value=tokens.get(index++);require(value.matches("[a-z_][a-z_0-9.]*|[0-9]+(?:\\.[0-9]+)?|'(?:''|[^'])*'"),"INVALID_METADATA_OPERAND");if(value.matches("[0-9].*"))value=new BigDecimal(value).stripTrailingZeros().toPlainString();if(take("(")){var args=new ArrayList<String>();if(!take(")")){do{args.add(read(0));}while(take(","));need(")");}return value+"("+String.join(",",args)+")";}return value;}
    }
}
