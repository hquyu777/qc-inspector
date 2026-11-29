package com.qcinspector.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 装配。数据源复用 spring.datasource（与 JdbcTemplate / PgVectorStore 同池）；
 * 全局配置见 application.yml（mybatis-plus.*）。
 */
@Configuration
@MapperScan("com.qcinspector.mapper")
public class MybatisPlusConfig {
}
