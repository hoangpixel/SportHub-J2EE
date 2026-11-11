package com.sporthub.service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;

/** Small fail-closed expression parser for the v1 CHECK/CASE grammar; never executes SQL. */
final class SeasonSqlExpression {
    record Node(String op,List<Node> args) {
        String signature() { return op+(args.isEmpty()?"":"("+String.join(",",args.stream().map(Node::signature).toList())+")"); }
    }
    static String canonical(String sql) {
        // INFORMATION_SCHEMA serializes quotes with backslashes and charset introducers.
        String text=sql.replaceAll("\\\\+(?=')", "").replaceAll("(?i)_utf8mb[34](?=')", "");
        var parser=new SeasonSqlExpression(text);Node result=parser.or();
        if(parser.at!=parser.tokens.size())throw new IllegalArgumentException("Unsupported SQL expression tail");
        return result.signature();
    }
    final List<String> tokens=new ArrayList<>(); int at;
    SeasonSqlExpression(String text) {
        var pattern=Pattern.compile("\\s+|`(?:``|[^`])*`|'(?:''|[^'])*'|(?:\\d+(?:\\.\\d+)?)|[A-Za-z_][A-Za-z_0-9]*|>=|<=|<>|!=|[=<>+*/(),-]");
        var match=pattern.matcher(text);int end=0;
        while(match.find()){if(match.start()!=end)throw new IllegalArgumentException("Unsupported SQL token");String token=match.group();if(!token.isBlank())tokens.add(token);end=match.end();}
        if(end!=text.length())throw new IllegalArgumentException("Unsupported SQL character");
    }
    boolean take(String s) {if(at<tokens.size()&&tokens.get(at).equalsIgnoreCase(s)){at++;return true;}return false;}
    void need(String s) {if(!take(s))throw new IllegalArgumentException("Expected SQL token "+s);}
    String pop(){if(at==tokens.size())throw new IllegalArgumentException("Incomplete SQL expression");return tokens.get(at++);}
    Node atom(String s){return new Node(s,List.of());}
    Node node(String op,Node... children){return new Node(op,List.of(children));}
    Node logical(String op,Node a,Node b){
        var parts=new TreeMap<String,Node>();for(Node n:List.of(a,b))for(Node p:n.op().equals(op)?n.args():List.of(n))parts.put(p.signature(),p);
        return new Node(op,new ArrayList<>(parts.values()));
    }
    Node or(){Node n=and();while(take("or"))n=logical("or",n,and());return n;}
    Node and(){Node n=compare();while(take("and"))n=logical("and",n,compare());return n;}
    Node compare(){
        Node left=add();
        if(take("is")){boolean not=take("not");need("null");return node(not?"is-not-null":"is-null",left);}
        if(take("in")){need("(");var values=new TreeMap<String,Node>();do{var value=add();values.put(value.signature(),value);}while(take(","));need(")");return node("in",left,new Node("set",new ArrayList<>(values.values())));}
        for(String op:List.of(">=","<=","<>","!=","=",">","<"))if(take(op))return node(op.equals("!=")?"<>":op,left,add());
        return left;
    }
    Node add(){Node n=multiply();while(true){if(take("+"))n=node("+",n,multiply());else if(take("-"))n=node("-",n,multiply());else return n;}}
    Node multiply(){Node n=primary();while(true){if(take("*"))n=node("*",n,primary());else if(take("/"))n=node("/",n,primary());else return n;}}
    Node primary(){
        if(take("(")){Node n=or();need(")");return n;}
        if(take("-"))return node("neg",primary());
        if(take("case")){need("when");Node condition=or();need("then");Node yes=or();need("else");Node no=or();need("end");return node("case",condition,yes,no);}
        String token=pop();
        if(token.startsWith("'"))return atom("str:"+token.substring(1,token.length()-1).replace("''", "'"));
        if(token.matches("\\d+(\\.\\d+)?"))return atom("num:"+new BigDecimal(token).stripTrailingZeros().toPlainString());
        if(token.equalsIgnoreCase("null"))return atom("null");
        String id=token.replace("`", "").toLowerCase(Locale.ROOT);
        if(!id.matches("[a-z_][a-z_0-9]*"))throw new IllegalArgumentException("Invalid SQL identifier");
        if(take("(")){var args=new ArrayList<Node>();if(!take(")")){do{args.add(or());}while(take(","));need(")");}return new Node("call:"+id,args);}
        return atom("id:"+id);
    }
}
