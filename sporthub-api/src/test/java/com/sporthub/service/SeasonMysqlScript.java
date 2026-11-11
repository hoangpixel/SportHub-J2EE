package com.sporthub.service;

import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Statement reader preserves quoted literals/comments, supports DELIMITER, and never shells SQL. */
final class SeasonMysqlScript {
    static String withoutLeadingComments(String sql) {
        String value=sql.strip();
        while(true){if(value.startsWith("--")||value.startsWith("#")){int end=value.indexOf('\n');value=end<0?"":value.substring(end+1).stripLeading();}
            else if(value.startsWith("/*")){int end=value.indexOf("*/");if(end<0)throw new IllegalArgumentException("Unclosed SQL comment");value=value.substring(end+2).stripLeading();}else return value;}
    }
    static List<String> statements(String sql) {
        var result=new ArrayList<String>();var pending=new StringBuilder();String delimiter=";";char quote=0;boolean line=false,block=false;
        for(int i=0;i<sql.length();i++){
            char c=sql.charAt(i),next=i+1<sql.length()?sql.charAt(i+1):0;
            if(line){pending.append(c);if(c=='\n')line=false;continue;}
            if(block){pending.append(c);if(c=='*'&&next=='/'){pending.append(next);i++;block=false;}continue;}
            if(quote!=0){pending.append(c);if(c=='\\'&&i+1<sql.length())pending.append(sql.charAt(++i));else if(c==quote){if(next==quote){pending.append(next);i++;}else quote=0;}continue;}
            if((i==0||sql.charAt(i-1)=='\n')&&sql.regionMatches(true,i,"DELIMITER ",0,10)){
                if(!withoutLeadingComments(pending.toString()).isBlank())throw new IllegalArgumentException("DELIMITER inside pending statement");
                int end=sql.indexOf('\n',i);if(end<0)end=sql.length();delimiter=sql.substring(i+10,end).trim();if(delimiter.isEmpty())throw new IllegalArgumentException("Empty delimiter");pending.setLength(0);i=end-1;continue;
            }
            if(sql.startsWith(delimiter,i)){String value=pending.toString().trim();if(!value.isEmpty())result.add(value);pending.setLength(0);i+=delimiter.length()-1;continue;}
            pending.append(c);
            if(c=='\''||c=='"'||c=='`')quote=c;
            else if(c=='#'||(c=='-'&&next=='-'&&(i+2==sql.length()||Character.isWhitespace(sql.charAt(i+2)))))line=true;
            else if(c=='/'&&next=='*'){pending.append(next);i++;block=true;}
        }
        if(quote!=0||block||!withoutLeadingComments(pending.toString()).isBlank())throw new IllegalArgumentException("Incomplete SQL script");
        return result;
    }
    static List<String> execute(Connection c,Path path)throws Exception {return execute(c,Files.readString(path));}
    static List<String> execute(Connection c,String sql)throws Exception {
        var statuses=new ArrayList<String>();for(String text:statements(sql)){
            if(withoutLeadingComments(text).isBlank())continue;
            try(var statement=c.createStatement()){boolean result=statement.execute(text);do{if(result)try(var rows=statement.getResultSet()){while(rows.next())if("migration_status".equalsIgnoreCase(rows.getMetaData().getColumnLabel(1)))statuses.add(rows.getString(1));}result=statement.getMoreResults();}while(result||statement.getUpdateCount()!=-1);}
        }return statuses;
    }
}
