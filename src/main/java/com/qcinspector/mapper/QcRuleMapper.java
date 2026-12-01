package com.qcinspector.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qcinspector.entity.QcRule;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** qc_rule 数据访问（MyBatis-Plus BaseMapper；keywords text[] 经 TextArrayTypeHandler 映射） */
public interface QcRuleMapper extends BaseMapper<QcRule> {

    /** 必检且启用的规则编号：每单必判、不走向量召回，直接全量并入候选集（排除逻辑删除） */
    @Select("SELECT code FROM qc_rule WHERE always_check = true AND enabled = true AND status_cd = 1000 ORDER BY code")
    List<String> selectAlwaysCheckCodes();
}
