package com.sporthubrank.persistence;

import java.sql.*;
import java.time.LocalDateTime;
import org.hibernate.type.descriptor.*;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.jdbc.*;

/** DATETIME literal mapping for Match timestamps. Hibernate 6.4's Timestamp/Calendar bridge
 * shifts LocalDateTime through the JVM zone when jdbc.time_zone=UTC. JDBC 4.2 LocalDateTime
 * preserves the stored literal instead: Season callers supply UTC, legacy callers retain their
 * existing local literals. No global timezone, column type, converter or scanning changes.
 */
public final class LiteralDateTimeJdbcType extends TimestampJdbcType {
    @Override public <X> ValueBinder<X> getBinder(JavaType<X> type) {
        return new BasicBinder<X>(type,this) {
            @Override protected void doBind(PreparedStatement s,X value,int index,WrapperOptions options) throws SQLException {
                s.setObject(index,type.unwrap(value,LocalDateTime.class,options));
            }
            @Override protected void doBind(CallableStatement s,X value,String name,WrapperOptions options) throws SQLException {
                s.setObject(name,type.unwrap(value,LocalDateTime.class,options));
            }
        };
    }
    @Override public <X> ValueExtractor<X> getExtractor(JavaType<X> type) {
        return new BasicExtractor<X>(type,this) {
            @Override protected X doExtract(ResultSet s,int index,WrapperOptions options) throws SQLException {
                return type.wrap(s.getObject(index,LocalDateTime.class),options);
            }
            @Override protected X doExtract(CallableStatement s,int index,WrapperOptions options) throws SQLException {
                return type.wrap(s.getObject(index,LocalDateTime.class),options);
            }
            @Override protected X doExtract(CallableStatement s,String name,WrapperOptions options) throws SQLException {
                return type.wrap(s.getObject(name,LocalDateTime.class),options);
            }
        };
    }
}
