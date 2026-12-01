package com.qcinspector.handler;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * PG int[] ↔ List&lt;Integer&gt; 类型处理器（qc_result.evidence 依据句 seq 数组使用）。
 * 生效前提：实体 @TableName(autoResultMap = true) + 字段 @TableField(typeHandler = ...)。
 */
@MappedTypes(List.class)
public class IntArrayTypeHandler extends BaseTypeHandler<List<Integer>> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, List<Integer> parameter, JdbcType jdbcType)
            throws SQLException {
        Connection conn = ps.getConnection();
        Integer[] items = parameter.toArray(new Integer[0]);
        ps.setArray(i, conn.createArrayOf("int4", items));
    }

    @Override
    public List<Integer> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return toList(rs.getArray(columnName));
    }

    @Override
    public List<Integer> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return toList(rs.getArray(columnIndex));
    }

    @Override
    public List<Integer> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return toList(cs.getArray(columnIndex));
    }

    private static List<Integer> toList(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object[] items = (Object[]) array.getArray();
        if (items == null) {
            return List.of();
        }
        return java.util.Arrays.stream(items)
                .map(item -> ((Number) item).intValue())
                .toList();
    }
}
