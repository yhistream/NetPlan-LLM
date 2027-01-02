package com.guet.netplanllm.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.guet.netplanllm.algorithm.acl.AclAction;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.plan.NetworkPlan;
import com.guet.netplanllm.algorithm.plan.PlanAssembler;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.routing.RouteEntry;
import com.guet.netplanllm.algorithm.routing.RouteTable;
import com.guet.netplanllm.algorithm.simulation.TrafficPattern;
import com.guet.netplanllm.algorithm.simulation.metrics.Bottleneck;
import com.guet.netplanllm.algorithm.simulation.metrics.BottleneckReason;
import com.guet.netplanllm.algorithm.simulation.metrics.CongestionEvent;
import com.guet.netplanllm.algorithm.simulation.metrics.LinkUtilization;
import com.guet.netplanllm.algorithm.simulation.model.TimedHop;
import com.guet.netplanllm.algorithm.simulation.testcase.Expectation;
import com.guet.netplanllm.algorithm.topology.HopAction;
import com.guet.netplanllm.algorithm.validation.IssueCategory;
import com.guet.netplanllm.algorithm.validation.IssueSource;
import com.guet.netplanllm.algorithm.validation.Severity;
import com.guet.netplanllm.algorithm.validation.ValidationIssue;
import com.guet.netplanllm.common.LlmStage;
import com.guet.netplanllm.common.RoundOutcome;
import com.guet.netplanllm.common.SessionStatus;
import com.guet.netplanllm.entity.AclEntity;
import com.guet.netplanllm.entity.AclRuleEntity;
import com.guet.netplanllm.entity.LlmCallLogEntity;
import com.guet.netplanllm.entity.PlanRoundEntity;
import com.guet.netplanllm.entity.PlanningSessionEntity;
import com.guet.netplanllm.entity.RequirementSpecEntity;
import com.guet.netplanllm.entity.RoutingEntryEntity;
import com.guet.netplanllm.entity.SimulationMetricsEntity;
import com.guet.netplanllm.entity.SimulationResultEntity;
import com.guet.netplanllm.entity.SubnetAllocationEntity;
import com.guet.netplanllm.entity.TestCaseEntity;
import com.guet.netplanllm.entity.TopologyDeviceEntity;
import com.guet.netplanllm.entity.TopologyLinkEntity;
import com.guet.netplanllm.entity.ValidationIssueEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
class PersistenceIntegrationTest {

    private static final Set<String> EXPECTED_TABLES = Set.of(
            "planning_session", "requirement_spec", "plan_round", "subnet_allocation",
            "topology_device", "topology_link", "routing_entry", "acl", "acl_rule",
            "validation_issue", "test_case", "simulation_result", "simulation_metrics",
            "llm_call_log");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlanningSessionMapper planningSessionMapper;

    @Autowired
    private RequirementSpecMapper requirementSpecMapper;

    @Autowired
    private PlanRoundMapper planRoundMapper;

    @Autowired
    private SubnetAllocationMapper subnetAllocationMapper;

    @Autowired
    private TopologyDeviceMapper topologyDeviceMapper;

    @Autowired
    private TopologyLinkMapper topologyLinkMapper;

    @Autowired
    private RoutingEntryMapper routingEntryMapper;

    @Autowired
    private AclMapper aclMapper;

    @Autowired
    private AclRuleMapper aclRuleMapper;

    @Autowired
    private ValidationIssueMapper validationIssueMapper;

    @Autowired
    private TestCaseMapper testCaseMapper;

    @Autowired
    private SimulationResultMapper simulationResultMapper;

    @Autowired
    private SimulationMetricsMapper simulationMetricsMapper;

    @Autowired
    private LlmCallLogMapper llmCallLogMapper;

    @AfterEach
    void cleanDatabase() {
        planningSessionMapper.delete(new QueryWrapper<>());
    }

    @Test
    void flywayCreatesExpectedTables() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class);

        assertTrue(tables.containsAll(EXPECTED_TABLES),
                () -> "缺少表：" + EXPECTED_TABLES.stream().filter(table -> !tables.contains(table)).toList());
        assertTrue(tables.contains("flyway_schema_history"), "Flyway 历史表未建立，迁移可能未执行");
    }

    @Test
    void auditFieldsAreFilledAutomatically() {
        PlanningSessionEntity session = newSession("研发部与财务部互通，带宽不低于 80Mbps");
        planningSessionMapper.insert(session);

        assertNotNull(session.getId(), "自增主键未回填");
        PlanningSessionEntity loaded = planningSessionMapper.selectById(session.getId());
        assertNotNull(loaded.getCreatedAt(), "created_at 未由 MetaObjectHandler 填充");
        assertNotNull(loaded.getUpdatedAt(), "updated_at 未由 MetaObjectHandler 填充");
        assertTrue(!loaded.getUpdatedAt().isBefore(loaded.getCreatedAt()));

        loaded.setStatus(SessionStatus.RUNNING);
        planningSessionMapper.updateById(loaded);
        PlanningSessionEntity updated = planningSessionMapper.selectById(session.getId());
        assertTrue(!updated.getUpdatedAt().isBefore(updated.getCreatedAt()));
        assertEquals(SessionStatus.RUNNING, updated.getStatus());
    }

    @Test
    void optimisticLockRejectsStaleUpdate() {
        PlanningSessionEntity session = newSession("乐观锁验证");
        planningSessionMapper.insert(session);

        PlanningSessionEntity first = planningSessionMapper.selectById(session.getId());
        assertEquals(0, first.getVersion());
        first.setStatus(SessionStatus.RUNNING);
        assertEquals(1, planningSessionMapper.updateById(first), "首次更新应成功并把版本推进到 1");
        assertEquals(1, planningSessionMapper.selectById(session.getId()).getVersion());

        PlanningSessionEntity stale = new PlanningSessionEntity();
        stale.setId(session.getId());
        stale.setVersion(0);
        stale.setStatus(SessionStatus.CONVERGED);
        assertEquals(0, planningSessionMapper.updateById(stale), "过期版本号的更新必须被拒绝");

        PlanningSessionEntity current = planningSessionMapper.selectById(session.getId());
        assertEquals(SessionStatus.RUNNING, current.getStatus(), "被拒绝的更新不得改写状态");
        assertEquals(1, current.getVersion());
    }

    @Test
    void aclRuleSeqMustBeUniqueWithinAcl() {
        PlanningSessionEntity session = newSession("ACL 序号唯一性");
        planningSessionMapper.insert(session);
        PlanRoundEntity round = newRound(session.getId(), emptyPlan());
        planRoundMapper.insert(round);

        AclEntity acl = newAcl(round.getId());
        aclMapper.insert(acl);
        aclRuleMapper.insert(newAclRule(acl.getId(), 10, "10.0.0.0/24"));

        assertThrows(DuplicateKeyException.class,
                () -> aclRuleMapper.insert(newAclRule(acl.getId(), 10, "10.0.1.0/24")),
                "同一 ACL 内规则序号必须唯一");
    }

    @Test
    void everyTableRoundTripsAndCascades() {
        RequirementSpec spec = c1Spec();
        NetworkPlan plan = assemble(spec);

        PlanningSessionEntity session = newSession(spec.rawText());
        planningSessionMapper.insert(session);

        RequirementSpecEntity specEntity = new RequirementSpecEntity();
        specEntity.setSessionId(session.getId());
        specEntity.setSpecJson(spec);
        requirementSpecMapper.insert(specEntity);
        assertEquals(spec, requirementSpecMapper.selectById(specEntity.getId()).getSpecJson(),
                "spec_json 往返后必须与原始 RequirementSpec 完全一致");

        PlanRoundEntity round = newRound(session.getId(), plan);
        planRoundMapper.insert(round);
        assertEquals(plan, planRoundMapper.selectById(round.getId()).getPlanJson(),
                "plan_json 往返后必须与原始 NetworkPlan 完全一致");
        Integer planJsonLength = jdbcTemplate.queryForObject(
                "SELECT CHAR_LENGTH(plan_json) FROM plan_round WHERE id = ?", Integer.class, round.getId());
        assertNotNull(planJsonLength);
        assertTrue(planJsonLength > 1000, "plan_json 实际长度过小，未能验证 JSON 列的大字段容量：" + planJsonLength);

        insertSubnetAllocations(round.getId(), plan);
        assertEquals(plan.addressPlan().subnets().size(),
                subnetAllocationMapper.selectCount(new QueryWrapper<SubnetAllocationEntity>()
                        .eq("round_id", round.getId())).intValue());
        SubnetAllocationEntity firstSubnet = plan.addressPlan().subnets().isEmpty() ? null
                : subnetAllocationMapper.selectOne(new QueryWrapper<SubnetAllocationEntity>()
                .eq("round_id", round.getId())
                .eq("subnet_id", plan.addressPlan().subnets().getFirst().subnetId()));
        assertNotNull(firstSubnet);
        assertEquals(plan.addressPlan().subnets().getFirst().gatewayIp(), firstSubnet.getGatewayIp());
        assertEquals(plan.addressPlan().subnets().getFirst().utilization(), firstSubnet.getUtilization());

        insertTopology(round.getId(), plan);
        assertEquals(plan.topologyPlan().devices().size(),
                topologyDeviceMapper.selectCount(new QueryWrapper<TopologyDeviceEntity>()
                        .eq("round_id", round.getId())).intValue());
        assertEquals(plan.topologyPlan().links().size(),
                topologyLinkMapper.selectCount(new QueryWrapper<TopologyLinkEntity>()
                        .eq("round_id", round.getId())).intValue());
        TopologyLinkEntity firstLink = topologyLinkMapper.selectOne(new QueryWrapper<TopologyLinkEntity>()
                .eq("round_id", round.getId())
                .eq("link_id", plan.topologyPlan().links().getFirst().linkId()));
        assertNotNull(firstLink);
        assertEquals(plan.topologyPlan().links().getFirst().bandwidthMbps(), firstLink.getBandwidthMbps());
        assertEquals(plan.topologyPlan().links().getFirst().queueCapacityPackets(), firstLink.getQueueCapacity());
        assertEquals(plan.topologyPlan().links().getFirst().propagationDelayMs(), firstLink.getPropDelayMs());
        assertEquals(plan.topologyPlan().links().getFirst().up(), firstLink.getUp());

        insertRoutingEntries(round.getId(), plan);
        assertTrue(routingEntryMapper.selectCount(new QueryWrapper<RoutingEntryEntity>()
                .eq("round_id", round.getId())) > 0);
        RouteEntry sampleEntry = plan.routingPlan().routeTables().getFirst().entries().getFirst();
        RoutingEntryEntity firstRoute = routingEntryMapper.selectOne(new QueryWrapper<RoutingEntryEntity>()
                .eq("round_id", round.getId())
                .eq("dest", sampleEntry.dest())
                .eq("prefix_len", sampleEntry.prefixLength()));
        assertNotNull(firstRoute);
        assertEquals(sampleEntry.source(), firstRoute.getSource());
        assertEquals(sampleEntry.areaId(), firstRoute.getAreaId());
        assertEquals(sampleEntry.outInterface(), firstRoute.getOutInterface());

        AclEntity acl = newAcl(round.getId());
        aclMapper.insert(acl);
        AclRuleEntity rule = newAclRule(acl.getId(), 10, "10.0.0.0/24");
        aclRuleMapper.insert(rule);
        AclRuleEntity loadedRule = aclRuleMapper.selectById(rule.getId());
        assertEquals(AclAction.DENY, loadedRule.getAction());
        assertEquals("TCP", loadedRule.getProtocol());
        assertEquals("10.0.0.0/24", loadedRule.getSrc());
        assertEquals("ANY", loadedRule.getDst());
        assertEquals("ANY", loadedRule.getPort());
        assertEquals("禁止研发部访问财务部", loadedRule.getDescription());

        ValidationIssueEntity issue = new ValidationIssueEntity();
        issue.setRoundId(round.getId());
        ValidationIssue issueRecord = new ValidationIssue(IssueSource.SIMULATION, Severity.ERROR,
                IssueCategory.BOTTLENECK, "C3", "link:CORE-ACCESS1", "链路队列溢出", "p95 排队时延 64ms");
        issue.setSource(issueRecord.source());
        issue.setCategory(issueRecord.category());
        issue.setSeverity(issueRecord.severity());
        issue.setCaseId(issueRecord.caseId());
        issue.setLocation(issueRecord.location());
        issue.setMessage(issueRecord.message());
        issue.setEvidence(issueRecord.evidence());
        validationIssueMapper.insert(issue);
        ValidationIssueEntity loadedIssue = validationIssueMapper.selectById(issue.getId());
        assertEquals(IssueSource.SIMULATION, loadedIssue.getSource());
        assertEquals(IssueCategory.BOTTLENECK, loadedIssue.getCategory());
        assertEquals("C3", loadedIssue.getCaseId());

        TestCaseEntity testCase = newTestCase(round.getId());
        testCaseMapper.insert(testCase);
        TestCaseEntity loadedCase = testCaseMapper.selectById(testCase.getId());
        assertEquals(TrafficPattern.CONSTANT_RATE, loadedCase.getTrafficPattern());
        assertEquals(Expectation.SHOULD_REACH, loadedCase.getExpectation());
        assertEquals(1000, loadedCase.getPacketSize());

        List<TimedHop> hops = List.of(sampleHop());
        SimulationResultEntity result = new SimulationResultEntity();
        result.setRoundId(round.getId());
        result.setCaseId("C3");
        result.setPacketId("C3-flow1-7");
        result.setSeq(7);
        result.setDropReason(hops.isEmpty() ? null : com.guet.netplanllm.algorithm.topology.DropReason.QUEUE_OVERFLOW);
        result.setDropDevice("CORE-ACCESS1");
        result.setDropTimeMs(412.0);
        result.setHopsJson(hops);
        simulationResultMapper.insert(result);
        assertEquals(hops, simulationResultMapper.selectById(result.getId()).getHopsJson(),
                "hops_json 往返后必须与原始 TimedHop 列表一致");

        SimulationMetricsEntity metrics = newMetrics(round.getId());
        simulationMetricsMapper.insert(metrics);
        SimulationMetricsEntity loadedMetrics = simulationMetricsMapper.selectById(metrics.getId());
        assertEquals(metrics.getRepresentativePathJson(), loadedMetrics.getRepresentativePathJson());
        assertEquals(metrics.getLinkUtilizationJson(), loadedMetrics.getLinkUtilizationJson());
        assertEquals(metrics.getCongestionEventsJson(), loadedMetrics.getCongestionEventsJson());
        assertEquals(metrics.getBottlenecksJson(), loadedMetrics.getBottlenecksJson());

        LlmCallLogEntity callLog = new LlmCallLogEntity();
        callLog.setSessionId(session.getId());
        callLog.setStage(LlmStage.PLANNING);
        callLog.setPromptDigest("sha256:9f2c…");
        callLog.setResponseDigest("sha256:41ab…");
        callLog.setTokens(812);
        callLog.setLatencyMs(2130L);
        llmCallLogMapper.insert(callLog);
        assertEquals(LlmStage.PLANNING, llmCallLogMapper.selectById(callLog.getId()).getStage());

        planningSessionMapper.deleteById(session.getId());

        assertEquals(0, requirementSpecMapper.selectCount(new QueryWrapper<>()).intValue(),
                "requirement_spec 未随会话级联删除");
        assertEquals(0, planRoundMapper.selectCount(new QueryWrapper<>()).intValue(),
                "plan_round 未随会话级联删除");
        assertEquals(0, subnetAllocationMapper.selectCount(new QueryWrapper<>()).intValue(),
                "subnet_allocation 未随轮次级联删除");
        assertEquals(0, topologyDeviceMapper.selectCount(new QueryWrapper<>()).intValue(),
                "topology_device 未随轮次级联删除");
        assertEquals(0, topologyLinkMapper.selectCount(new QueryWrapper<>()).intValue(),
                "topology_link 未随轮次级联删除");
        assertEquals(0, routingEntryMapper.selectCount(new QueryWrapper<>()).intValue(),
                "routing_entry 未随轮次级联删除");
        assertEquals(0, aclMapper.selectCount(new QueryWrapper<>()).intValue(),
                "acl 未随轮次级联删除");
        assertEquals(0, aclRuleMapper.selectCount(new QueryWrapper<>()).intValue(),
                "acl_rule 未随 ACL 级联删除");
        assertEquals(0, validationIssueMapper.selectCount(new QueryWrapper<>()).intValue(),
                "validation_issue 未随轮次级联删除");
        assertEquals(0, testCaseMapper.selectCount(new QueryWrapper<>()).intValue(),
                "test_case 未随轮次级联删除");
        assertEquals(0, simulationResultMapper.selectCount(new QueryWrapper<>()).intValue(),
                "simulation_result 未随轮次级联删除");
        assertEquals(0, simulationMetricsMapper.selectCount(new QueryWrapper<>()).intValue(),
                "simulation_metrics 未随轮次级联删除");
        assertEquals(0, llmCallLogMapper.selectCount(new QueryWrapper<>()).intValue(),
                "llm_call_log 未随会话级联删除");
    }

    private static PlanningSessionEntity newSession(String rawText) {
        PlanningSessionEntity session = new PlanningSessionEntity();
        session.setRawText(rawText);
        session.setStatus(SessionStatus.PENDING);
        session.setVersion(0);
        session.setMaxRounds(3);
        return session;
    }

    private static PlanRoundEntity newRound(Long sessionId, NetworkPlan plan) {
        PlanRoundEntity round = new PlanRoundEntity();
        round.setSessionId(sessionId);
        round.setRoundNo(1);
        round.setPlanJson(plan);
        round.setOutcome(RoundOutcome.PENDING);
        return round;
    }

    private static AclEntity newAcl(Long roundId) {
        AclEntity acl = new AclEntity();
        acl.setRoundId(roundId);
        acl.setName("ACL-ISOLATION");
        acl.setDevice("CORE-ACCESS1");
        acl.setIface("Gi0/1");
        acl.setDirection(Direction.IN);
        acl.setPurpose(AclPurpose.ISOLATION);
        return acl;
    }

    private static AclRuleEntity newAclRule(Long aclId, int seq, String srcCidr) {
        AclRuleEntity rule = new AclRuleEntity();
        rule.setAclId(aclId);
        rule.setSeq(seq);
        rule.setAction(AclAction.DENY);
        rule.setProtocol("TCP");
        rule.setSrc(srcCidr);
        rule.setDst("ANY");
        rule.setPort("ANY");
        rule.setDescription("禁止研发部访问财务部");
        return rule;
    }

    private static TestCaseEntity newTestCase(Long roundId) {
        TestCaseEntity testCase = new TestCaseEntity();
        testCase.setRoundId(roundId);
        testCase.setCaseId("C1");
        testCase.setSrcDept("研发部");
        testCase.setDstDept("财务部");
        testCase.setSrcIp("10.0.0.10");
        testCase.setDstIp("10.0.1.10");
        testCase.setProtocol("TCP");
        testCase.setDstPort(443);
        testCase.setPacketCount(400);
        testCase.setPacketSize(1000);
        testCase.setStartTimeMs(0.0);
        testCase.setIntervalMs(2.0);
        testCase.setTrafficPattern(TrafficPattern.CONSTANT_RATE);
        testCase.setBurstIntensity(0.0);
        testCase.setParallelFlows(1);
        testCase.setExpectation(Expectation.SHOULD_REACH);
        testCase.setPurpose("部门间正常流量连通性");
        return testCase;
    }

    private static TimedHop sampleHop() {
        return new TimedHop("ACCESS1", "Gi0/1", 1.5, "10.0.1.0/24", null,
                "Gi0/2", "10.0.2.1", 3.25, 0, HopAction.ROUTE);
    }

    private static SimulationMetricsEntity newMetrics(Long roundId) {
        SimulationMetricsEntity metrics = new SimulationMetricsEntity();
        metrics.setRoundId(roundId);
        metrics.setCaseId("C2");
        metrics.setPassed(false);
        metrics.setTotalSent(400);
        metrics.setDelivered(336);
        metrics.setDropped(64);
        metrics.setInFlight(0);
        metrics.setDeliveryRate(0.84);
        metrics.setLatencyMinMs(4.5);
        metrics.setLatencyAvgMs(22.6);
        metrics.setLatencyP95Ms(64.0);
        metrics.setLatencyMaxMs(81.2);
        metrics.setFailureDetailsTruncated(false);
        metrics.setRepresentativePathJson(List.of(sampleHop()));
        metrics.setLinkUtilizationJson(List.of(new LinkUtilization("CORE-ACCESS1", 0.85, 12, 64)));
        metrics.setCongestionEventsJson(List.of(new CongestionEvent("CORE-ACCESS1", 120.0, 480.0, 64)));
        metrics.setBottlenecksJson(List.of(
                new Bottleneck("CORE-ACCESS1", BottleneckReason.QUEUE_OVERFLOW, 1.4, 64, 64.0),
                new Bottleneck("CORE-ACCESS2", BottleneckReason.HIGH_UTILIZATION, 0.92, 0, 0.0)));
        return metrics;
    }

    private static RequirementSpec c1Spec() {
        return new RequirementSpec("研发部 100 人，财务部 50 人，两部门互通且带宽不低于 80Mbps",
                List.of(new Department("研发部", 100, false), new Department("财务部", 50, false)),
                List.of(new InterconnectRule("研发部", "财务部", List.of(), 80),
                        new InterconnectRule("研发部", "财务部", List.of(), 80)),
                List.of(),
                new NetworkConstraints("10.0.0.0/16", 5, Redundancy.NONE, 20,
                        NetworkConstraints.DEFAULT_LINK_PROVISIONING_FACTOR));
    }

    private static NetworkPlan assemble(RequirementSpec spec) {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate(spec.constraints().addressPool(),
                spec.departments(), spec.constraints().maxSubnets());
        return PlanAssembler.assemble(spec, subnets, PlanSkeleton.empty());
    }

    private static NetworkPlan emptyPlan() {
        return assemble(c1Spec());
    }

    private void insertSubnetAllocations(Long roundId, NetworkPlan plan) {
        for (SubnetAllocation allocation : plan.addressPlan().subnets()) {
            SubnetAllocationEntity entity = new SubnetAllocationEntity();
            entity.setRoundId(roundId);
            entity.setSubnetId(allocation.subnetId());
            entity.setDept(allocation.deptName());
            entity.setVlan(allocation.vlanId());
            entity.setPrefixLen(allocation.prefixLength());
            entity.setNetwork(allocation.networkAddress());
            entity.setBroadcast(allocation.broadcastAddress());
            entity.setGatewayIp(allocation.gatewayIp());
            entity.setFirstHostIp(allocation.firstHostIp());
            entity.setLastHostIp(allocation.lastHostIp());
            entity.setCapacity(allocation.capacity());
            entity.setRequiredHosts(allocation.requiredHosts());
            entity.setUtilization(allocation.utilization());
            subnetAllocationMapper.insert(entity);
        }
    }

    private void insertTopology(Long roundId, NetworkPlan plan) {
        plan.topologyPlan().devices().forEach(device -> {
            TopologyDeviceEntity entity = new TopologyDeviceEntity();
            entity.setRoundId(roundId);
            entity.setDeviceId(device.id());
            entity.setType(device.type());
            entity.setName(device.name());
            topologyDeviceMapper.insert(entity);
        });
        plan.topologyPlan().links().forEach(link -> {
            TopologyLinkEntity entity = new TopologyLinkEntity();
            entity.setRoundId(roundId);
            entity.setLinkId(link.linkId());
            entity.setFromDevice(link.fromDevice());
            entity.setFromIf(link.fromIf());
            entity.setToDevice(link.toDevice());
            entity.setToIf(link.toIf());
            entity.setBandwidthMbps(link.bandwidthMbps());
            entity.setQueueCapacity(link.queueCapacityPackets());
            entity.setPropDelayMs(link.propagationDelayMs());
            entity.setUp(link.up());
            topologyLinkMapper.insert(entity);
        });
    }

    private void insertRoutingEntries(Long roundId, NetworkPlan plan) {
        for (RouteTable table : plan.routingPlan().routeTables()) {
            for (RouteEntry entry : table.entries()) {
                RoutingEntryEntity entity = new RoutingEntryEntity();
                entity.setRoundId(roundId);
                entity.setDeviceId(table.deviceId());
                entity.setDest(entry.dest());
                entity.setPrefixLen(entry.prefixLength());
                entity.setNextHop(entry.nextHop());
                entity.setOutInterface(entry.outInterface());
                entity.setMetric(entry.metric());
                entity.setSource(entry.source());
                entity.setAreaId(entry.areaId());
                routingEntryMapper.insert(entity);
            }
        }
    }
}