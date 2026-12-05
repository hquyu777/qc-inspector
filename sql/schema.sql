-- ============================================================
-- qc-inspector 数据库结构（DDL 唯一权威来源）
-- 版本 v1.6 / 2026-12-02
-- ------------------------------------------------------------
-- 用法：DBeaver 里整段执行。全文件幂等，可重复运行。
-- 说明：其他文档（README / 设计说明 / 每日细则）中的 DDL 均为片段摘录，
--       以本文件为准；结构有变更时先改本文件，再同步文档。
-- ============================================================


-- ============================================================
-- 0. 扩展（必须在建表之前执行）
-- ============================================================
CREATE EXTENSION IF NOT EXISTS vector;
-- 不需要 pgcrypto：PG 11+ 已内置 sha256()，用于计算 content_hash


-- ============================================================
-- 1. qc_rule  规则定义（知识，无向量）
-- ============================================================
CREATE TABLE IF NOT EXISTS qc_rule (
    code         varchar(32) PRIMARY KEY,
    name         varchar(64)  NOT NULL,
    category     varchar(32),
    detect_type  varchar(16)  NOT NULL,
    strategy     varchar(16)  NOT NULL,
    keywords     text[],
    judge_prompt text         NOT NULL,
    always_check boolean      DEFAULT false,
    severity     smallint     DEFAULT 3,
    weight       numeric(4,2) DEFAULT 1.0,
    enabled      boolean      DEFAULT true,
    position_window smallint  NOT NULL DEFAULT 3,
    status_cd    smallint     NOT NULL DEFAULT 1000,
    CONSTRAINT ck_qc_rule_status_cd CHECK (status_cd IN (1000, 2000))
);

COMMENT ON TABLE  qc_rule IS '质检规则定义。业务可配置，变更不需重启应用。评测时按 name 与标注类型名对齐';

COMMENT ON COLUMN qc_rule.code         IS '规则编码，主键。格式 R + 三位数字，如 R101、R113。代码与文档中引用此编码';
COMMENT ON COLUMN qc_rule.name         IS '规则名称。必须与质检标注中的违规类型名一致（如「未告知资费」），评测按名称对齐，不一致会导致召回率算错且不报错';
COMMENT ON COLUMN qc_rule.category     IS '规则分类。取值：服务规范 / 营销规范 / 合规。仅用于分组统计与报告展示，不参与判定';
COMMENT ON COLUMN qc_rule.detect_type  IS '检测类型。取值：PRECISE 精确型（位置固定，如开场语）/ APPEAR 出现型（说了某类话）/ MISSING 缺失型（该说没说）/ TEMPORAL 时序型（先后顺序错）/ DEGREE 程度型（主观判断）';
COMMENT ON COLUMN qc_rule.strategy     IS '执行策略。取值：KEYWORD_ONLY 仅正则不调模型（0 token，须 always_check=true）/ WINDOW_ONLY 以召回命中句为种子开证据窗口交模型确认（约 600-1800 token，须 always_check=false）/ LLM_ONLY 直接读全文交模型判定（约 2600 token，通常 always_check=true）。取值与 qc_result.strategy 保持一致';
COMMENT ON COLUMN qc_rule.keywords     IS '关键词数组（text[]）。仅 KEYWORD_ONLY 策略使用：PRECISE 用于位置判定（如前3轮是否出现问候语）。WINDOW_ONLY 已改为由召回命中句开证据窗口，关键词不参与判定；MISSING / TEMPORAL / DEGREE 故意留空，写法 ARRAY[]::text[]';
COMMENT ON COLUMN qc_rule.judge_prompt IS '判定口径，作为 system prompt 直接喂给模型。须包含三部分：什么算违规、什么不算违规、是否只统计坐席发言。只写「是否XX」会导致模型乱判';
COMMENT ON COLUMN qc_rule.always_check IS '是否每单必检，不依赖检索召回。配置约束：KEYWORD_ONLY 须为 true（0 token，且"没说过某句话"无语义可召回）；WINDOW_ONLY 须为 false（设为 true 时召回 SQL 会排除它，永远拿不到窗口种子，静默判 MISS）；LLM_ONLY 视情况（MISSING / TEMPORAL / DEGREE 为 true）。当前 8 条为 true：R101/R102（KEYWORD_ONLY）+ 6 条 LLM_ONLY';
COMMENT ON COLUMN qc_rule.severity     IS '严重程度，1-5，5 最严重。仅用于报告排序与展示，不参与扣分计算';
COMMENT ON COLUMN qc_rule.weight       IS '扣分权重，默认 1.0。多条规则命中时按此累加；Demo 阶段可各规则独立展示不汇总';
COMMENT ON COLUMN qc_rule.enabled      IS '是否启用，默认 true。false 时不进入判定流程，也不进候选集';
COMMENT ON COLUMN qc_rule.position_window IS 'PRECISE 型位置窗口：关键词须出现在首尾各 N 句内（按 seq 计，用户句占位）。默认 3；R101 取 3、R102 取 2。非 PRECISE 规则忽略此值';
COMMENT ON COLUMN qc_rule.status_cd    IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000。查询须按 status_cd = 1000 过滤（MyBatis-Plus 全局逻辑删除已接入：BaseMapper 自动过滤，手写 SQL 手动过滤）';


-- ============================================================
-- 2. qc_sample  样例句（知识，含向量）
-- ============================================================
CREATE TABLE IF NOT EXISTS qc_sample (
    id            bigserial PRIMARY KEY,
    rule_code     varchar(32) NOT NULL,
    content       text        NOT NULL,
    content_hash  char(64)    NOT NULL,
    label         varchar(16) NOT NULL,
    note          text,
    source_call   varchar(32),
    created_by    varchar(32),
    embedding     vector(1024),
    status_cd     smallint     NOT NULL DEFAULT 1000,
    CONSTRAINT ck_qc_sample_status_cd CHECK (status_cd IN (1000, 2000))
);

COMMENT ON TABLE  qc_sample IS '典型违规/合规样例。正负例必须配对存在；只有正例时模型会形成「这类词都违规」的刻板印象。few-shot 一次取 2 正 2 负';

COMMENT ON COLUMN qc_sample.id           IS '自增主键，无业务含义';
COMMENT ON COLUMN qc_sample.rule_code    IS '所属规则编码，逻辑外键指向 qc_rule.code。一条规则建议 10-50 条样例，超过 50 条收益递减';
COMMENT ON COLUMN qc_sample.content      IS '样例原句，单句。应写真实口语表达，不要写规则描述——规则描述属说明书语言，与口语不同分布，做检索 query 会失效';
COMMENT ON COLUMN qc_sample.content_hash IS 'content 的 sha256 十六进制值（恒 64 位）。与 rule_code 组成唯一索引用于幂等去重：同句同规则不会重复插入。输入必须为 UTF-8 字节，与 Java 侧一致';
COMMENT ON COLUMN qc_sample.label        IS '样例性质。取值：VIOLATION 违规（正例，9字符）/ COMPLIANT 合规（负例，9字符，字面像但实际不违规）。负例只能人工标注，模型生成不出来';
COMMENT ON COLUMN qc_sample.note         IS '标注理由，说明为何判违规或合规。用于复核与回溯，不参与检索';
COMMENT ON COLUMN qc_sample.source_call  IS '来源受理单号，可追溯到具体一通通话。人工构造填 construct。用于回答「这些样例哪来的」';
COMMENT ON COLUMN qc_sample.created_by   IS '标注人标识或来源系统。用于区分人工标注与批量构造';
COMMENT ON COLUMN qc_sample.embedding    IS '文本向量，维度须与 embedding 模型一致（当前 1024）。由应用批量写入，入库时可为 NULL。暂不建 HNSW 索引——样例库低于 1000 条时顺序扫描更快';
COMMENT ON COLUMN qc_sample.status_cd    IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000。查询须按 status_cd = 1000 过滤（MyBatis-Plus 全局逻辑删除已接入：BaseMapper 自动过滤，手写 SQL 手动过滤）';


-- ============================================================
-- 3. qc_call  受理单主表（元数据，前端列表页数据源）
-- ============================================================
CREATE TABLE IF NOT EXISTS qc_call (
    id            bigserial PRIMARY KEY,
    order_id      varchar(32)  UNIQUE NOT NULL,
    business_type varchar(32),
    agent_no      varchar(32),
    called_at     timestamptz,
    original_name varchar(255),
    object_key    varchar(256) NOT NULL,
    file_size     bigint,
    content_hash  char(64),
    char_count    int,
    turn_count    int,
    status        varchar(16)  NOT NULL DEFAULT 'PENDING',
    hit_count     smallint     DEFAULT 0,
    score         numeric(5,2),
    error_msg     text,
    created_at    timestamptz  DEFAULT now(),
    judged_at     timestamptz,
    status_cd     smallint     NOT NULL DEFAULT 1000,
    CONSTRAINT ck_qc_call_status_cd CHECK (status_cd IN (1000, 2000))
);

COMMENT ON TABLE  qc_call IS '受理单主表。记录对话文件存储位置与判定汇总，同时作为前端列表页的主表。明细判定结果落在 qc_result，列表页只读本表';

COMMENT ON COLUMN qc_call.id            IS '自增主键，无业务含义';
COMMENT ON COLUMN qc_call.order_id      IS '受理单号，业务主键，全局唯一。与一通通话一一对应，是外部系统的对接标识';
COMMENT ON COLUMN qc_call.business_type IS '业务类型。取值示例：套餐变更 / 套餐降档 / 宽带报装 / 资费咨询 / 投诉处理 / 挽留。用于列表筛选与分场景统计';
COMMENT ON COLUMN qc_call.agent_no      IS '坐席工号。用于按坐席聚合质检结果；不应存姓名等个人信息';
COMMENT ON COLUMN qc_call.called_at     IS '通话发生时间，业务时间。列表页默认按此列倒序';
COMMENT ON COLUMN qc_call.original_name IS '上传时的原始文件名（含扩展名），用于溯源与前端展示。object_key 是内部规范化路径（按 order_id 生成），不可读，凡面向用户展示的文件名一律取本列。注意：真实业务文件名常含手机号、姓名、坐席工号等个人信息，展示前必须脱敏（如 138****5678_20261128.txt），禁止直接对外输出';
COMMENT ON COLUMN qc_call.object_key    IS '对话文件的 MinIO 对象键，格式 qc-calls/{yyyy}/{MM}/{order_id}.txt。按年月分目录，便于列举、归档与按批次清理。由系统生成，不存原始文件名';
COMMENT ON COLUMN qc_call.file_size     IS '文件字节数。用于排查异常小的文件（可能转写失败）';
COMMENT ON COLUMN qc_call.content_hash  IS '文件内容的 sha256 十六进制值。用于导入幂等：同一文件重复上传按内容判断而非文件名，避免重复质检';
COMMENT ON COLUMN qc_call.char_count    IS '有效对话字符数（不含静默段）。真实受理单约 1400-4200 字，可用于识别超短或超长异常样本';
COMMENT ON COLUMN qc_call.turn_count    IS '对话轮次数。真实受理单约 70-210 轮，与 char_count 一起用于估算 token 成本';
COMMENT ON COLUMN qc_call.status        IS '判定状态机。取值：PENDING 待质检 / PARSING 解析中 / JUDGING 判定中 / DONE 已完成 / FAILED 失败。用状态机而非布尔值，是为了区分「进行中」与「失败」，重试逻辑依赖它';
COMMENT ON COLUMN qc_call.hit_count     IS '命中规则数，判定汇总。冗余存在主表，供列表页直接读取，避免每行去 qc_result 聚合（一屏 20 行即 20 次子查询）';
COMMENT ON COLUMN qc_call.score         IS '质检得分，百分制，两位小数。计算规则：100 - Σ(命中规则 weight × 10)，下限 0';
COMMENT ON COLUMN qc_call.error_msg     IS '失败原因。status = FAILED 时写入异常摘要，供排查与重试判断';
COMMENT ON COLUMN qc_call.created_at    IS '记录创建时间，默认 now()。用于统计导入吞吐';
COMMENT ON COLUMN qc_call.judged_at     IS '判定完成时间。减去 created_at 即单通处理耗时，用于性能观测';
COMMENT ON COLUMN qc_call.status_cd     IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000。查询须按 status_cd = 1000 过滤（MyBatis-Plus 全局逻辑删除已接入：BaseMapper 自动过滤，手写 SQL 手动过滤）';


-- ============================================================
-- 4. 索引
-- ============================================================
CREATE UNIQUE INDEX IF NOT EXISTS uk_sample_rule_hash  ON qc_sample(rule_code, content_hash);
CREATE        INDEX IF NOT EXISTS idx_sample_rule      ON qc_sample(rule_code);
CREATE        INDEX IF NOT EXISTS idx_call_status_time ON qc_call(status, called_at DESC);
CREATE        INDEX IF NOT EXISTS idx_call_order       ON qc_call(order_id);

-- 暂不建向量索引：qc_sample 少于 1000 条时顺序扫描仅 10-30ms（瓶颈是内存带宽），
-- HNSW 图遍历是随机访问反而更慢。超过 1000 条再执行：
-- CREATE INDEX idx_sample_emb ON qc_sample USING hnsw (embedding vector_cosine_ops);


-- ============================================================
-- 5. qc_result  明细判定结果（一条规则一行，重判覆盖：先删后插）
-- ============================================================
CREATE TABLE IF NOT EXISTS qc_result (
    id          bigserial PRIMARY KEY,
    call_id     bigint      NOT NULL REFERENCES qc_call(id),
    order_id    varchar(32) NOT NULL,
    rule_code   varchar(32) NOT NULL,
    rule_name   varchar(64),
    strategy    varchar(16),
    path        varchar(16) NOT NULL,
    verdict     varchar(16) NOT NULL,
    evidence    integer[],
    reason      text,
    tokens      int,
    latency_ms  bigint,
    created_at  timestamptz DEFAULT now(),
    status_cd   smallint    NOT NULL DEFAULT 1000,
    CONSTRAINT ck_qc_result_status_cd CHECK (status_cd IN (1000, 2000))
);

CREATE INDEX IF NOT EXISTS idx_result_call  ON qc_result(call_id);
CREATE INDEX IF NOT EXISTS idx_result_order ON qc_result(order_id);
-- 部分唯一索引：只约束有效行，使重判「先删后插」不与已失效（status_cd=2000）的历史行冲突
CREATE UNIQUE INDEX IF NOT EXISTS uk_result_call_rule
    ON qc_result (call_id, rule_code) WHERE status_cd = 1000;

COMMENT ON TABLE  qc_result IS '明细判定结果：每次判定一条规则一行，重判覆盖（先删后插）。判定汇总冗余在 qc_call（hit_count/score），列表页只读主表，详情页 join 本表';
COMMENT ON COLUMN qc_result.call_id    IS '受理单主键，外键指向 qc_call.id';
COMMENT ON COLUMN qc_result.order_id   IS '受理单号冗余（与 qc_call.order_id 一致），便于按业务单号直查明细，免 join';
COMMENT ON COLUMN qc_result.rule_code  IS '规则编码';
COMMENT ON COLUMN qc_result.rule_name  IS '规则名称快照（判定时的名字，规则改名不影响历史明细展示）';
COMMENT ON COLUMN qc_result.strategy   IS '判定策略快照：KEYWORD_ONLY / WINDOW_ONLY / LLM_ONLY';
COMMENT ON COLUMN qc_result.path       IS '实际执行路径：KEYWORD 关键词直判 / LLM 大模型判定 / UNKNOWN 未知策略';
COMMENT ON COLUMN qc_result.verdict    IS '判定结论：HIT 命中违规 / MISS 未命中 / UNKNOWN 无法判定（引用校验不过或模型异常降级）';
COMMENT ON COLUMN qc_result.evidence   IS '依据句 seq 数组（int[]，全局编号，与对话轮次 seq 对齐）';
COMMENT ON COLUMN qc_result.reason     IS '判定理由（LLM 输出或关键词匹配说明）';
COMMENT ON COLUMN qc_result.tokens     IS '本次 LLM 调用消耗 token（关键词策略为 0）';
COMMENT ON COLUMN qc_result.latency_ms IS '单规则判定耗时（毫秒）';
COMMENT ON COLUMN qc_result.status_cd  IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000';


-- ============================================================
-- 附：变更记录
-- ------------------------------------------------------------
-- v1.0  2026-11-28  初版三表（qc_rule / qc_sample / qc_call）
--
-- v1.1  2026-11-29  label varchar(8) → varchar(16)
--                   原因：VIOLATION / COMPLIANT 均为 9 字符，插入时报
--                   "value too long for type character varying(8)"
--                   同时修正：扩展前置到文件头（原在末尾，全新库建表时
--                   vector 类型尚不可用）
--
-- v1.2  2026-11-29  精简：移除文件内的升级 ALTER 与校验查询，只保留结构定义
--
-- v1.3  2026-11-29  qc_call 新增 original_name varchar(255)
--                   原因：object_key 是按 order_id 生成的内部规范路径，不可读，
--                   前端列表页与业务对账都需要一个人类可识别的原始文件名
--
-- v1.4  2026-12-01  三表统一新增 status_cd smallint NOT NULL DEFAULT 1000
-- v1.5  2026-12-01  新增 qc_result 明细判定结果表（结构化输出已定稿：
--                   verdict/evidence/reason/path/tokens/latency_ms；冗余 order_id 业务单号）；
--                   判定完成回写 qc_call（status=DONE、hit_count、score、judged_at）
--                   取值：1000=有效，2000=失效（逻辑删除）；CHECK 约束禁止其他值
--                   本版仅改 DDL：应用查询尚未接入过滤，唯一索引仍覆盖失效记录，
--                   因此 status_cd=2000 后同一业务键（order_id / rule_code+content_hash）
--                   仍不可重新插入；如需支持重建，后续再改部分唯一索引
--
-- v1.6  2026-12-02  ① qc_rule 新增 position_window smallint NOT NULL DEFAULT 3
--                   （PRECISE 型位置窗口，按 seq 计；R102 取 2，其余默认 3）
--                   ② qc_result 的 uk_result_call_rule 由普通唯一约束改为部分唯一索引
--                   （WHERE status_cd = 1000），修复重判「先删后插」与失效历史行冲突
--
-- 附注 A（v1.0 → v1.1 升级，已建过旧表时手工执行一次）：
--   ALTER TABLE qc_sample ALTER COLUMN label TYPE varchar(16);
--
-- 附注 B（v1.2 → v1.3 升级，已建过旧表时手工执行一次）：
--   ALTER TABLE qc_call ADD COLUMN original_name varchar(255);
--   COMMENT ON COLUMN qc_call.original_name IS '上传时的原始文件名（含扩展名），用于溯源与前端展示。注意：真实业务文件名常含手机号、姓名、坐席工号等个人信息，展示前必须脱敏，禁止直接对外输出';
--
-- 附注 C（v1.3 → v1.4 升级，已建过旧表时手工执行一次）：
--   ALTER TABLE qc_rule   ADD COLUMN status_cd smallint NOT NULL DEFAULT 1000;
--   ALTER TABLE qc_sample ADD COLUMN status_cd smallint NOT NULL DEFAULT 1000;
--   ALTER TABLE qc_call   ADD COLUMN status_cd smallint NOT NULL DEFAULT 1000;
--   ALTER TABLE qc_rule   ADD CONSTRAINT ck_qc_rule_status_cd   CHECK (status_cd IN (1000, 2000));
--   ALTER TABLE qc_sample ADD CONSTRAINT ck_qc_sample_status_cd CHECK (status_cd IN (1000, 2000));
--   ALTER TABLE qc_call   ADD CONSTRAINT ck_qc_call_status_cd   CHECK (status_cd IN (1000, 2000));
--   COMMENT ON COLUMN qc_rule.status_cd   IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000。查询须按 status_cd = 1000 过滤（MyBatis-Plus 全局逻辑删除已接入：BaseMapper 自动过滤，手写 SQL 手动过滤）';
--   COMMENT ON COLUMN qc_sample.status_cd IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000。查询须按 status_cd = 1000 过滤（MyBatis-Plus 全局逻辑删除已接入：BaseMapper 自动过滤，手写 SQL 手动过滤）';
--   COMMENT ON COLUMN qc_call.status_cd   IS '逻辑状态标记：1000=有效，2000=失效（逻辑删除）。默认 1000。查询须按 status_cd = 1000 过滤（MyBatis-Plus 全局逻辑删除已接入：BaseMapper 自动过滤，手写 SQL 手动过滤）';
--
-- 附注 D（v1.5 qc_result 补 order_id：已建过 qc_result 的库手工执行一次；空表可跳过回填）：
--   ALTER TABLE qc_result ADD COLUMN order_id varchar(32);
--   UPDATE qc_result r SET order_id = c.order_id FROM qc_call c WHERE r.call_id = c.id;
--   ALTER TABLE qc_result ALTER COLUMN order_id SET NOT NULL;
--   CREATE INDEX IF NOT EXISTS idx_result_order ON qc_result(order_id);
--
-- 附注 E（v1.5 → v1.6 升级，已建过旧表时手工执行一次）：
--   ALTER TABLE qc_rule ADD COLUMN position_window smallint NOT NULL DEFAULT 3;
--   COMMENT ON COLUMN qc_rule.position_window IS 'PRECISE 型位置窗口：关键词须出现在首尾各 N 句内（按 seq 计，用户句占位）。默认 3；R101 取 3、R102 取 2。非 PRECISE 规则忽略此值';
--   UPDATE qc_rule SET position_window = 2 WHERE code = 'R102';
--   ALTER TABLE qc_result DROP CONSTRAINT uk_result_call_rule;
--   CREATE UNIQUE INDEX IF NOT EXISTS uk_result_call_rule ON qc_result (call_id, rule_code) WHERE status_cd = 1000;
--
-- 已建（v1.5 定稿，原「待建」条目移除）：
--   qc_result  明细判定结果，一条规则一行：call_id(外键)/order_id(冗余单号)/rule_code/rule_name/
--              strategy/path(KEYWORD|LLM|UNKNOWN)/verdict(HIT|MISS|UNKNOWN)/evidence(句号数组)/
--              reason/tokens/latency_ms/status_cd；uk(call_id, rule_code)
-- ============================================================
