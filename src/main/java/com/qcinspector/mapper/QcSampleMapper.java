package com.qcinspector.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qcinspector.entity.QcSample;
import com.qcinspector.service.recall.RecallMatchRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** qc_sample 数据访问（MyBatis-Plus BaseMapper；embedding 经 setSql CAST 写入，不在实体中） */
public interface QcSampleMapper extends BaseMapper<QcSample> {

    /**
     * 规则召回明细：全部对话轮次向量与样例库逐一算余弦相似度，单条 SQL 完成（README 链路②：批量不循环）。
     * 双数组 multi-arg unnest 按下标 zip，保证句内容与向量同行对齐（两数组由调用方保证等长）。
     * 注意：两个数组分隔符不同——向量串用 '|'（写死在 SQL，字面量本身不含 '|'），内容串用 sep。
     * 只取 label='VIOLATION' 正例：正例相似才算规则命中，COMPLIANT 负例相似恰说明语句合规。
     * 排除 always_check=true 的必检规则：每单必判、不依赖检索，召回结果里不需要它们。
     *
     * @param vectors       轮次向量字面量串，'|' 分隔（字面量本身不含 '|'）
     * @param contents      轮次内容串，按 sep 分隔（与 vectors 下标一一对应）
     * @param sep           contents 的分隔符（控制字符，正文中不会出现）
     * @param distanceLimit 余弦距离上限（= 1 - 相似度阈值；pgvector <=> 为余弦距离）
     * @return 命中明细投影（仅启用规则的 VIOLATION 正例，不含 seq），按相似度降序
     */
    @Select("SELECT s.rule_code AS \"ruleCode\", "
            + "q.c AS \"hitContent\", "
            + "s.content AS \"sampleContent\", "
            + "1 - (s.embedding <=> CAST(q.v AS vector)) AS \"similarity\" "
            + "FROM qc_sample s "
            + "JOIN qc_rule r ON r.code = s.rule_code AND r.enabled = true AND r.always_check = false "
            + "CROSS JOIN unnest(string_to_array(#{vectors}, '|'), string_to_array(#{contents}, #{sep})) AS q(v, c) "
            + "WHERE s.label = 'VIOLATION' "
            + "AND s.embedding <=> CAST(q.v AS vector) < #{distanceLimit} "
            + "ORDER BY \"similarity\" DESC")
    List<RecallMatchRow> selectRecallMatches(@Param("vectors") String vectors,
                                          @Param("contents") String contents,
                                          @Param("sep") String sep,
                                          @Param("distanceLimit") double distanceLimit);
}
