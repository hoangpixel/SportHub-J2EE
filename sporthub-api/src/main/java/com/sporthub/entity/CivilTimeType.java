package com.sporthub.entity;

import java.io.Serializable;
import java.sql.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.usertype.UserType;

public final class CivilTimeType implements UserType<LocalTime> {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss.SSSSSS");

    public int getSqlType() {
        return Types.TIME;
    }

    @Override
    public int getDefaultSqlPrecision(
            org.hibernate.dialect.Dialect dialect,
            org.hibernate.type.descriptor.jdbc.JdbcType jdbcType) {
        return 6;
    }

    public Class<LocalTime> returnedClass() {
        return LocalTime.class;
    }

    public boolean equals(LocalTime a, LocalTime b) {
        return Objects.equals(a, b);
    }

    public int hashCode(LocalTime t) {
        return Objects.hashCode(t);
    }

    public LocalTime nullSafeGet(
            ResultSet rs, int position, SharedSessionContractImplementor session, Object owner)
            throws SQLException {
        String value = rs.getString(position);
        return value == null ? null : LocalTime.parse(value);
    }

    public void nullSafeSet(
            PreparedStatement st,
            LocalTime value,
            int position,
            SharedSessionContractImplementor session)
            throws SQLException {
        if (value == null) st.setNull(position, Types.TIME);
        else {
            if (value.getNano() % 1000 != 0)
                throw new IllegalArgumentException("MICROSECOND_CIVIL_TIME_REQUIRED");
            st.setString(position, FORMAT.format(value));
        }
    }

    public LocalTime deepCopy(LocalTime value) {
        return value;
    }

    public boolean isMutable() {
        return false;
    }

    public Serializable disassemble(LocalTime value) {
        return value;
    }

    public LocalTime assemble(Serializable value, Object owner) {
        return (LocalTime) value;
    }

    public LocalTime replace(LocalTime original, LocalTime target, Object owner) {
        return original;
    }
}
