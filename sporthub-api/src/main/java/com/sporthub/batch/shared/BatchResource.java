package com.sporthub.batch.shared;

import java.util.*;

/** Extension point: fields are allowlisted by each resource, never arbitrary bean properties. */
public interface BatchResource {
    record Actor(long id,String username){}
    String id();
    List<String> importColumns();
    Set<String> exportColumns();
    String importPermission();
    String exportPermission();
    default Set<String> secretColumns(){return Set.of();}
    default List<String> duplicateKeys(List<String> row){return List.of();}
    default List<String> instructions(){return List.of();}
    default Map<String,String> catchUpAction(){return Map.of();}
    List<String> validate(List<String> row);
    void write(List<String> row);
    List<Map<String,Object>> exportPage(Map<String,String> filters,int page,int size);
    /** Worker-safe actor scope. Unimplemented adapters fail closed instead of inheriting global scope. */
    default List<String> validateForActor(Actor actor,List<String> row){throw new SecurityException("RESOURCE_SCOPE_NOT_IMPLEMENTED");}
    default void writeForActor(Actor actor,List<String> row){throw new SecurityException("RESOURCE_SCOPE_NOT_IMPLEMENTED");}
    default List<Map<String,Object>> exportForActor(Actor actor,Map<String,String> filters,int page,int size){throw new SecurityException("RESOURCE_SCOPE_NOT_IMPLEMENTED");}
    default void validateFilters(Map<String,String> filters){if(!filters.isEmpty())throw new IllegalArgumentException("FILTER_UNSUPPORTED");}
}
