-- NetPlan-LLM 初始化脚本
-- 所有表统一 created_at / updated_at，由 MyBatis-Plus MetaObjectHandler 自动填充；
-- 连续量统一用 DOUBLE，避免 BigDecimal 与算法层 double 之间来回转换。

CREATE TABLE planning_session
(
    id         BIGINT   NOT NULL AUTO_INCREMENT COMMENT '会话主键',
    raw_text   TEXT     NOT NULL COMMENT '用户原始自然语言需求',
    status     VARCHAR(16) NOT NULL COMMENT 'PENDING/RUNNING/CONVERGED/FAILED/CANCELED',
    version    INT      NOT NULL DEFAULT 0 COMMENT '乐观锁版本号，防止同一会话被并发触发闭环',
    max_rounds INT      NOT NULL COMMENT '本轮允许的最大迭代轮数（创建时快照）',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_planning_session_status (status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '规划会话';

CREATE TABLE requirement_spec
(
    id         BIGINT NOT NULL AUTO_INCREMENT,
    session_id BIGINT NOT NULL COMMENT '所属会话',
    spec_json  JSON   NOT NULL COMMENT 'RequirementSpec 结构化需求快照',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_requirement_spec_session (session_id),
    CONSTRAINT fk_requirement_spec_session FOREIGN KEY (session_id)
        REFERENCES planning_session (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '解析后的结构化需求（一会话一份）';

CREATE TABLE plan_round
(
    id         BIGINT NOT NULL AUTO_INCREMENT,
    session_id BIGINT NOT NULL COMMENT '所属会话',
    round_no   INT    NOT NULL COMMENT '轮次，从 1 开始',
    plan_json  JSON   NOT NULL COMMENT 'NetworkPlan 全量快照，保证每轮可复现',
    outcome    VARCHAR(16) NOT NULL COMMENT '本轮结论：CONVERGED/FAILED/PENDING',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_plan_round_session_no (session_id, round_no),
    CONSTRAINT fk_plan_round_session FOREIGN KEY (session_id)
        REFERENCES planning_session (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '每轮方案快照（论文修正记录的数据来源）';

CREATE TABLE subnet_allocation
(
    id             BIGINT NOT NULL AUTO_INCREMENT,
    round_id       BIGINT NOT NULL COMMENT '所属轮次',
    subnet_id      VARCHAR(32) NOT NULL COMMENT '子网标识',
    dept           VARCHAR(64) NOT NULL COMMENT '所属部门',
    vlan           VARCHAR(32) NOT NULL COMMENT 'VLAN 标识',
    prefix_len     TINYINT NOT NULL COMMENT '掩码前缀长度',
    network        VARCHAR(15) NOT NULL COMMENT '网络地址；cidr 形式仅在导出时由 network/prefix_len 拼接，不落库',
    broadcast      VARCHAR(15) NOT NULL COMMENT '广播地址',
    gateway_ip     VARCHAR(15) NOT NULL COMMENT '网关地址，由 CORE 的 SVI 持有',
    first_host_ip  VARCHAR(15) NOT NULL COMMENT '可用主机范围起点（不含网关）',
    last_host_ip   VARCHAR(15) NOT NULL COMMENT '可用主机范围终点（不含网关）',
    capacity       INT    NOT NULL COMMENT '可容纳主机数',
    required_hosts INT    NOT NULL COMMENT '需求主机数',
    utilization    DOUBLE NOT NULL COMMENT '主机利用率',
    created_at     DATETIME(3) NOT NULL,
    updated_at     DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_subnet_allocation_round_subnet (round_id, subnet_id),
    CONSTRAINT fk_subnet_allocation_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '编址表，列与 SubnetAllocation 逐字段一一对应';

CREATE TABLE topology_device
(
    id         BIGINT NOT NULL AUTO_INCREMENT,
    round_id   BIGINT NOT NULL COMMENT '所属轮次',
    device_id  VARCHAR(64) NOT NULL COMMENT '设备标识',
    type       VARCHAR(16) NOT NULL COMMENT 'ACCESS/CORE/EXIT',
    name       VARCHAR(64) NOT NULL COMMENT '设备显示名',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_topology_device_round_device (round_id, device_id),
    CONSTRAINT fk_topology_device_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '拓扑设备；管理地址不在本系统规划范围，故不设 mgmt_ip';

CREATE TABLE topology_link
(
    id             BIGINT NOT NULL AUTO_INCREMENT,
    round_id       BIGINT NOT NULL COMMENT '所属轮次',
    link_id        VARCHAR(128) NOT NULL COMMENT '有向链路标识',
    from_device    VARCHAR(64) NOT NULL COMMENT '源设备',
    from_if        VARCHAR(64) NOT NULL COMMENT '源接口',
    to_device      VARCHAR(64) NOT NULL COMMENT '目的设备',
    to_if          VARCHAR(64) NOT NULL COMMENT '目的接口',
    bandwidth_mbps INT    NOT NULL COMMENT '有向带宽（Mbps）',
    queue_capacity INT    NOT NULL COMMENT '队列容量（包）',
    prop_delay_ms  INT    NOT NULL COMMENT '传播时延（ms）',
    `up`           BOOLEAN NOT NULL COMMENT '链路可用状态，false 时仿真判 LINK_DOWN',
    created_at     DATETIME(3) NOT NULL,
    updated_at     DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_topology_link_round_link (round_id, link_id),
    CONSTRAINT fk_topology_link_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '有向链路，含仿真所需队列容量/传播时延/可用状态';

CREATE TABLE routing_entry
(
    id            BIGINT NOT NULL AUTO_INCREMENT,
    round_id      BIGINT NOT NULL COMMENT '所属轮次',
    device_id     VARCHAR(64) NOT NULL COMMENT '所属设备',
    dest          VARCHAR(15) NOT NULL COMMENT '目的网络地址',
    prefix_len    TINYINT NOT NULL COMMENT '掩码前缀长度',
    next_hop      VARCHAR(15) NULL COMMENT '下一跳地址，直连路由为空',
    out_interface VARCHAR(64) NOT NULL COMMENT '出接口',
    metric        INT    NOT NULL COMMENT '路由度量',
    source        VARCHAR(16) NOT NULL COMMENT 'CONNECTED/STATIC/OSPF',
    area_id       INT    NOT NULL COMMENT 'OSPF 区域号，单区域与静态路由均为 0',
    created_at    DATETIME(3) NOT NULL,
    updated_at    DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_routing_entry_round_device (round_id, device_id),
    CONSTRAINT fk_routing_entry_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '路由表';

CREATE TABLE acl
(
    id         BIGINT NOT NULL AUTO_INCREMENT,
    round_id   BIGINT NOT NULL COMMENT '所属轮次',
    name       VARCHAR(64) NOT NULL COMMENT 'ACL 名称',
    device     VARCHAR(64) NOT NULL COMMENT '挂载设备',
    iface      VARCHAR(64) NOT NULL COMMENT '挂载接口',
    direction  VARCHAR(8) NOT NULL COMMENT 'IN/OUT',
    purpose    VARCHAR(16) NOT NULL COMMENT 'SECURITY/ISOLATION，决定命中后返回 ACL_DENY 还是 VLAN_ISOLATION',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_acl_round_device_iface (round_id, device, iface, direction),
    CONSTRAINT fk_acl_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT 'ACL 主体';

CREATE TABLE acl_rule
(
    id          BIGINT NOT NULL AUTO_INCREMENT,
    acl_id      BIGINT NOT NULL COMMENT '所属 ACL',
    seq         INT    NOT NULL COMMENT '规则序号，升序首条匹配',
    action      VARCHAR(8) NOT NULL COMMENT 'PERMIT/DENY',
    protocol    VARCHAR(16) NOT NULL COMMENT '协议，ANY 表示不限',
    src         VARCHAR(18) NOT NULL COMMENT '源地址或 CIDR',
    dst         VARCHAR(18) NOT NULL COMMENT '目的地址或 CIDR',
    port        VARCHAR(32) NOT NULL COMMENT '目的端口或端口范围，ANY 表示不限',
    description VARCHAR(255) NULL COMMENT '规则说明',
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_acl_rule_acl_seq (acl_id, seq),
    CONSTRAINT fk_acl_rule_acl FOREIGN KEY (acl_id)
        REFERENCES acl (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT 'ACL 规则，列与 AclRule 逐字段一一对应';

CREATE TABLE validation_issue
(
    id         BIGINT NOT NULL AUTO_INCREMENT,
    round_id   BIGINT NOT NULL COMMENT '所属轮次',
    source     VARCHAR(16) NOT NULL COMMENT 'LOGICAL/SIMULATION',
    category   VARCHAR(16) NOT NULL COMMENT 'ADDRESS/CONNECTIVITY/ACL/TOPOLOGY/ROUTING/BOTTLENECK/LATENCY',
    severity   VARCHAR(8) NOT NULL COMMENT 'ERROR/WARNING/INFO',
    case_id    VARCHAR(64) NULL COMMENT '关联用例，全局类问题为空',
    location   VARCHAR(255) NULL COMMENT '设备/子网/链路定位',
    message    TEXT NOT NULL COMMENT '问题描述',
    evidence   TEXT NULL COMMENT '证据：HopTrace 表格、Bottleneck 列表等',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_validation_issue_round_severity (round_id, severity),
    CONSTRAINT fk_validation_issue_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '验证证据';

CREATE TABLE test_case
(
    id              BIGINT NOT NULL AUTO_INCREMENT,
    round_id        BIGINT NOT NULL COMMENT '所属轮次',
    case_id         VARCHAR(64) NOT NULL COMMENT '用例编号',
    src_dept        VARCHAR(64) NOT NULL COMMENT '源部门',
    dst_dept        VARCHAR(64) NOT NULL COMMENT '目的部门',
    src_ip          VARCHAR(15) NOT NULL COMMENT '源地址',
    dst_ip          VARCHAR(15) NOT NULL COMMENT '目的地址',
    protocol        VARCHAR(16) NOT NULL COMMENT '协议',
    dst_port        INT    NOT NULL COMMENT '目的端口',
    packet_count    INT    NOT NULL COMMENT '发包数',
    packet_size     INT    NOT NULL COMMENT '单包字节数',
    start_time_ms   DOUBLE NOT NULL COMMENT '起始时刻（虚拟时钟，ms）',
    interval_ms     DOUBLE NOT NULL COMMENT '包间隔（ms）',
    traffic_pattern VARCHAR(16) NOT NULL COMMENT 'CONSTANT_RATE/POISSON/BURST',
    burst_intensity DOUBLE NOT NULL COMMENT '突发强度',
    parallel_flows  INT    NOT NULL COMMENT '并发流数',
    expectation     VARCHAR(16) NOT NULL COMMENT 'SHOULD_REACH/SHOULD_BLOCK',
    purpose         VARCHAR(64) NOT NULL COMMENT '用例用途说明',
    created_at      DATETIME(3) NOT NULL,
    updated_at      DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_test_case_round_case (round_id, case_id),
    CONSTRAINT fk_test_case_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '仿真测试用例集，列与 TestCase 逐字段一一对应';

CREATE TABLE simulation_result
(
    id           BIGINT NOT NULL AUTO_INCREMENT,
    round_id     BIGINT NOT NULL COMMENT '所属轮次',
    case_id      VARCHAR(64) NOT NULL COMMENT '所属用例',
    packet_id    VARCHAR(128) NOT NULL COMMENT '报文标识',
    seq          INT    NOT NULL COMMENT '包序号',
    drop_reason  VARCHAR(32) NOT NULL COMMENT 'DropReason',
    drop_device  VARCHAR(64) NOT NULL COMMENT '丢包设备',
    drop_time_ms DOUBLE NOT NULL COMMENT '丢包时刻（虚拟时钟，ms）',
    hops_json    JSON   NOT NULL COMMENT '已走过的逐跳记录',
    created_at   DATETIME(3) NOT NULL,
    updated_at   DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_simulation_result_round_case (round_id, case_id),
    CONSTRAINT fk_simulation_result_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '仅失败包落明细，成功包只进聚合统计';

CREATE TABLE simulation_metrics
(
    id                        BIGINT NOT NULL AUTO_INCREMENT,
    round_id                  BIGINT NOT NULL COMMENT '所属轮次',
    case_id                   VARCHAR(64) NOT NULL COMMENT '所属用例',
    passed                    BOOLEAN NOT NULL COMMENT '本用例是否通过',
    total_sent                INT    NOT NULL COMMENT '计划发包数',
    delivered                 INT    NOT NULL COMMENT '送达数',
    dropped                   INT    NOT NULL COMMENT '丢弃数',
    in_flight                 INT    NOT NULL COMMENT '仿真结束时仍在队列中的包数，缺失则不变式无法事后复核',
    delivery_rate             DOUBLE NOT NULL COMMENT '送达率',
    latency_min_ms            DOUBLE NOT NULL COMMENT '最小时延',
    latency_avg_ms            DOUBLE NOT NULL COMMENT '平均时延',
    latency_p95_ms            DOUBLE NOT NULL COMMENT 'p95 时延（nearest-rank）',
    latency_max_ms            DOUBLE NOT NULL COMMENT '最大时延',
    failure_details_truncated BOOLEAN NOT NULL COMMENT '失败明细是否被截断',
    representative_path_json  JSON NULL COMMENT '代表路径，供前端高亮',
    link_utilization_json     JSON NOT NULL COMMENT '链路利用率列表',
    congestion_events_json    JSON NOT NULL COMMENT '拥塞事件列表',
    bottlenecks_json          JSON NOT NULL COMMENT '结构化瓶颈列表',
    created_at                DATETIME(3) NOT NULL,
    updated_at                DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_simulation_metrics_round_case (round_id, case_id),
    CONSTRAINT fk_simulation_metrics_round FOREIGN KEY (round_id)
        REFERENCES plan_round (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '仿真指标汇总（论文数据来源）';

CREATE TABLE llm_call_log
(
    id              BIGINT NOT NULL AUTO_INCREMENT,
    session_id      BIGINT NOT NULL COMMENT '所属会话',
    stage           VARCHAR(16) NOT NULL COMMENT 'PARSING/PLANNING/REFLECTING',
    prompt_digest   VARCHAR(255) NOT NULL COMMENT '提示词脱敏摘要，绝不落原始 key',
    response_digest VARCHAR(255) NOT NULL COMMENT '响应脱敏摘要',
    tokens          INT    NOT NULL COMMENT 'token 消耗',
    latency_ms      BIGINT NOT NULL COMMENT '调用耗时',
    error           VARCHAR(255) NULL COMMENT '失败原因，成功为空',
    created_at      DATETIME(3) NOT NULL,
    updated_at      DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_llm_call_log_session_stage (session_id, stage),
    CONSTRAINT fk_llm_call_log_session FOREIGN KEY (session_id)
        REFERENCES planning_session (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT 'LLM 调用可观测性日志';