package com.qcinspector.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qcinspector.entity.QcSample;
import com.qcinspector.service.recall.RecallMatchRow;
import com.qcinspector.service.recall.RuleRecallStatRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

/** qc_sample 数据访问（MyBatis-Plus BaseMapper；embedding 经 setSql CAST 写入，不在实体中） */
public interface QcSampleMapper extends BaseMapper<QcSample> {

    /**
     * 规则级聚合：全部对话轮次向量与样例库比对后按规则聚合，单条 SQL 完成（README 链路②：批量不循环）。
     * 双数组 multi-arg unnest 按下标 zip，保证句内容与向量同行对齐（两数组由调用方保证等长）。
     * 注意：两个数组分隔符不同——向量串用 '|'（写死在 SQL，字面量本身不含 '|'），内容串用 sep。
     * 只取 label='VIOLATION' 正例：正例相似才算规则命中，COMPLIANT 负例相似恰说明语句合规。
     * 排除 always_check=true 的必检规则：每单必判、不依赖检索，召回结果里不需要它们。
     *
     * @param vectors    轮次向量字面量串，'|' 分隔（形如 [0.1,0.2,...]|[...]）
     * @param contents   轮次内容串，按 sep 分隔（与 vectors 下标一一对应）
     * @param sep        contents 的分隔符（控制字符，正文中不会出现）
     * @param supportSim 支撑命中下限（候选池只收相似度 ≥ 此值的比对）
     * @return 候选池内每条规则的 (ruleCode, maxSim, support)，按规则编号排序
     */
    @Select("SELECT s.rule_code AS \"ruleCode\", "
            + "MAX(1 - (s.embedding <=> CAST(q.v AS vector))) AS \"maxSim\", "
            + "COUNT(DISTINCT q.c) AS \"support\" "
            + "FROM qc_sample s "
            + "JOIN qc_rule r ON r.code = s.rule_code AND r.enabled = true AND r.always_check = false "
            + "CROSS JOIN unnest(string_to_array(#{vectors}, '|'), string_to_array(#{contents}, #{sep})) AS q(v, c) "
            + "WHERE s.label = 'VIOLATION' "
            + "AND s.status_cd = 1000 "
            + "AND (1 - (s.embedding <=> CAST(q.v AS vector))) >= #{supportSim} "
            + "GROUP BY s.rule_code "
            + "ORDER BY s.rule_code")
    List<RuleRecallStatRow> selectRuleStats(@Param("vectors") String vectors,
                                            @Param("contents") String contents,
                                            @Param("sep") String sep,
                                            @Param("supportSim") double supportSim);

    /**
     * 召回命中明细：只取指定规则的句子级比对（sim ≥ supportSim），供 seq 展开与展示。
     *
     * @param ruleCodes 已召回的规则编号串，',' 分隔（如 R101,R113）
     * @return 命中明细投影（不含 seq），按相似度降序
     */
    @Select("SELECT s.rule_code AS \"ruleCode\", "
            + "q.c AS \"hitContent\", "
            + "s.content AS \"sampleContent\", "
            + "1 - (s.embedding <=> CAST(q.v AS vector)) AS \"similarity\" "
            + "FROM qc_sample s "
            + "JOIN qc_rule r ON r.code = s.rule_code AND r.enabled = true AND r.always_check = false "
            + "CROSS JOIN unnest(string_to_array(#{vectors}, '|'), string_to_array(#{contents}, #{sep})) AS q(v, c) "
            + "WHERE s.label = 'VIOLATION' "
            + "AND s.status_cd = 1000 "
            + "AND (1 - (s.embedding <=> CAST(q.v AS vector))) >= #{supportSim} "
            + "AND s.rule_code = ANY(string_to_array(#{ruleCodes}, ',')) "
            + "ORDER BY \"similarity\" DESC")
    List<RecallMatchRow> selectMatchDetails(@Param("vectors") String vectors,
                                            @Param("contents") String contents,
                                            @Param("sep") String sep,
                                            @Param("ruleCodes") String ruleCodes,
                                            @Param("supportSim") double supportSim);

    /**
     * few-shot 样例：按规则批量取有效样例（正负例混排，VIOLATION 在前），供判定 prompt 参考。
     * 一次查询取回全部候选规则的样例，避免逐规则查库；每规则取几条由调用方裁剪。
     *
     * @param ruleCodes 规则编号串，',' 分隔
     * @return 样例列表（ruleCode / content / label），按规则、label 降序、id 升序
     */
    @Select("SELECT rule_code AS \"ruleCode\", content, label "
            + "FROM qc_sample "
            + "WHERE rule_code = ANY(string_to_array(#{ruleCodes}, ',')) "
            + "AND status_cd = 1000 "
            + "ORDER BY rule_code, label DESC, id")
    List<QcSample> selectSamplesByRules(@Param("ruleCodes") String ruleCodes);
}
