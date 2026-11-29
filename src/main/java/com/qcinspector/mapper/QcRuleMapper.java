package com.qcinspector.mapper;

import org.apache.ibatis.annotations.Select;

import java.util.List;

/** qc_rule 数据访问（当前仅需编号查询；实体/CRUD 待规则管理功能时再建） */
public interface QcRuleMapper {

    /** 必检且启用的规则编号：每单必判、不走向量召回，直接全量并入候选集 */
    @Select("SELECT code FROM qc_rule WHERE always_check = true AND enabled = true ORDER BY code")
    List<String> selectAlwaysCheckCodes();
}
