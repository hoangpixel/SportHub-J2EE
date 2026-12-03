package com.sporthub.batch.catalog;

import java.util.regex.Pattern;

/** Human-readable CSV text; never writes cleaned values back to the catalog. */
final class CatalogExportText {
    private static final Pattern FACILITIES=Pattern.compile("<!--FACILITIES:.*?(?:-->|$)",Pattern.DOTALL);
    static String description(String value){
        if(value==null)return "";
        return FACILITIES.matcher(value).replaceAll("").replaceAll("[\\s\\p{Z}]+"," ").trim();
    }
}
