package com.guet.netplanllm.algorithm.simulation;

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
import com.guet.netplanllm.algorithm.simulation.metrics.Bottleneck;
import com.guet.netplanllm.algorithm.simulation.metrics.BottleneckReason;
import com.guet.netplanllm.algorithm.simulation.metrics.CongestionEvent;
import com.guet.netplanllm.algorithm.simulation.metrics.LinkUtilization;
import com.guet.netplanllm.algorithm.simulation.metrics.SimulationReport;
import com.guet.netplanllm.algorithm.simulation.testcase.TestCase;
import com.guet.netplanllm.algorithm.simulation.testcase.TestCaseGenerator;
import com.guet.netplanllm.algorithm.simulation.testcase.TestCaseSet;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.algorithm.topology.TopologyIndex;
import com.guet.netplanllm.algorithm.validation.IssueCategory;
import com.guet.netplanllm.algorithm.validation.IssueSource;
import com.guet.netplanllm.algorithm.validation.Severity;
import com.guet.netplanllm.algorithm.validation.ValidationIssue;
import com.guet.netplanllm.algorithm.validation.connectivity.HopByHopTracer;
import com.guet.netplanllm.algorithm.validation.connectivity.TraceOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationEngineTest {

    private static final int MAX_SUBNETS = 5;

    private static final String DEPT_FIN = "财务部";

    private static final String DEPT_DEV = "研发部";

    private static final String CAPACITY_CASE_PREFIX = "TC-CAP-CR";

    private static final String BURST_CASE_PREFIX = "TC-CAP-BURST";

    private static final long SEED = 20270101L;

    private static final int MAX_SIM_TIME_MS = 5000;

    private static final int MAX_FAILURE_DETAILS = 20;

    private static final double TOLERANCE = 1e-6;

    private static final double SERVICE_TIME_MS = 0.08;

    private static final double PROPAGATION_MS = SimulationConstants.DEFAULT_PROPAGATION_DELAY_MS;

    private static final double ARRIVAL_PACKETS_PER_MS = 20.0;

    private record Fixture(NetworkPlan plan, TopologyIndex index, TestCaseSet cases) {

        TestCase caseStartingWith(String prefix) {
            return cases.cases().stream()
                    .filter(testCase -> testCase.caseId().startsWith(prefix))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("用例集缺少 " + prefix + " 用例"));
        }

        SimulationReport simulate(TestCase testCase, int maxLatencyMs) {
            return SimulationEngine.simulate(plan, index, testCase, SEED,
                    new SimulationSettings(MAX_SIM_TIME_MS, MAX_FAILURE_DETAILS, maxLatencyMs));
        }
    }

    private static Fixture fixture(RequirementSpec spec) {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate(spec.constraints().addressPool(),
                spec.departments(), spec.constraints().maxSubnets());
        NetworkPlan plan = PlanAssembler.assemble(spec, subnets, PlanSkeleton.empty());
        return new Fixture(plan, TopologyIndex.build(plan.topologyPlan(), subnets),
                TestCaseGenerator.generate(plan, spec));
    }

    private static RequirementSpec spec(List<InterconnectRule> interconnects, int maxLatencyMs) {
        return new RequirementSpec("C1/C2 黄金用例",
                List.of(new Department(DEPT_FIN, 120, false), new Department(DEPT_DEV, 120, false)),
                interconnects, List.of(),
                new NetworkConstraints("10.0.0.0/16", MAX_SUBNETS, Redundancy.NONE, maxLatencyMs, 0.6));
    }

    private static List<InterconnectRule> twoSameDirectionDemands() {
        return List.of(new InterconnectRule(DEPT_FIN, DEPT_DEV, List.of(), 80),
                new InterconnectRule(DEPT_FIN, DEPT_DEV, List.of(), 80));
    }

    private static Link sourceTrunk(NetworkPlan plan, String srcIp, TopologyIndex index) {
        String accessId = index.accessDeviceForHostIp(srcIp);
        return plan.topologyPlan().links().stream()
                .filter(link -> link.fromDevice().equals(accessId)
                        && link.toDevice().equals(TopologyDesigner.PRIMARY_CORE_ID))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("财务部接入交换机没有上行 trunk"));
    }

    private static LinkUtilization utilizationOf(SimulationReport report, String linkId) {
        return report.linkUtilizations().stream()
                .filter(utilization -> utilization.linkId().equals(linkId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("报告缺少链路 " + linkId + " 的利用率"));
    }

    private static Bottleneck bottleneckOf(SimulationReport report, BottleneckReason reason) {
        return report.bottlenecks().stream()
                .filter(bottleneck -> bottleneck.reason() == reason)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("报告缺少 " + reason + " 瓶颈"));
    }

    private static List<ValidationIssue> errorsOf(SimulationReport report, IssueCategory category) {
        return report.issues().stream()
                .filter(issue -> issue.severity() == Severity.ERROR && issue.category() == category)
                .toList();
    }

    private static TraceOutcome logicTrace(Fixture fixture, TestCase testCase) {
        return HopByHopTracer.trace(fixture.plan(), fixture.index(), testCase.caseId(),
                testCase.srcIp(), testCase.dstIp(), testCase.protocol(), testCase.dstPort());
    }

    @Test
    void scenarioC1OverloadsSourceTrunkWhileLogicValidationPasses() {
        Fixture fixture = fixture(spec(twoSameDirectionDemands(), 0));
        TestCase testCase = fixture.caseStartingWith(CAPACITY_CASE_PREFIX);
        Link trunk = sourceTrunk(fixture.plan(), testCase.srcIp(), fixture.index());
        assertEquals(100, trunk.bandwidthMbps());
        assertEquals(2, testCase.parallelFlows());
        assertEquals(TrafficPattern.CONSTANT_RATE, testCase.pattern());

        TraceOutcome logic = logicTrace(fixture, testCase);
        assertTrue(logic.connectivity().reachable(), "C1 前提：逻辑验证必须说通，否则场景退化");

        SimulationReport report = fixture.simulate(testCase, 0);

        assertEquals(20000, report.totalSent());
        assertTrue(report.dropped() > 0, "160 Mbps 叠加打 100 Mbps 链路必须触发队列溢出");
        assertEquals(0.65, report.deliveryRate(), 0.005);
        assertEquals(SimulationConstants.QUEUE_CAPACITY_PACKETS, utilizationOf(report, trunk.linkId()).maxQueueLength());
        assertEquals(trunk.linkId(), bottleneckOf(report, BottleneckReason.QUEUE_OVERFLOW).linkId());
        assertEquals(499 * SERVICE_TIME_MS,
                bottleneckOf(report, BottleneckReason.QUEUE_OVERFLOW).p95QueueDelayMs(), 0.5);
        assertEquals(fixture.index().accessDeviceForHostIp(testCase.srcIp()),
                report.failureDetails().getFirst().droppedAtDevice());
        assertFalse(report.passed(), "队列溢出用例不可能通过");
        assertEquals(1, errorsOf(report, IssueCategory.BOTTLENECK).size());
        assertEquals(IssueSource.SIMULATION, errorsOf(report, IssueCategory.BOTTLENECK).getFirst().source());
    }

    @Test
    void scenarioC1SteadyStateLossRatioMatchesArrivalToServiceRatio() {
        Fixture fixture = fixture(spec(twoSameDirectionDemands(), 0));
        TestCase testCase = fixture.caseStartingWith(CAPACITY_CASE_PREFIX);
        SimulationReport report = fixture.simulate(testCase, 0);

        CongestionEvent window = report.congestionEvents().getFirst();
        assertEquals(1, report.congestionEvents().size(), "丢包间隔远小于 10 ms 窗口，应聚成单个拥塞窗口");
        assertEquals(report.dropped(), window.droppedInWindow());
        double arrivalsInWindow = ARRIVAL_PACKETS_PER_MS * (window.endMs() - window.startMs());
        assertEquals(0.375, window.droppedInWindow() / arrivalsInWindow, 0.01,
                "稳态丢包率必须等于 1 - 服务率/到达率");
        assertEquals(0.65, report.delivered() / (double) report.totalSent(), 0.005,
                "整窗送达率因队列填充期（约 66.7 ms）抬高到约 65%");
    }

    @Test
    void scenarioC1LossOnlyHappensOnTheSaturatedUplink() {
        Fixture fixture = fixture(spec(twoSameDirectionDemands(), 0));
        TestCase testCase = fixture.caseStartingWith(CAPACITY_CASE_PREFIX);
        Link trunk = sourceTrunk(fixture.plan(), testCase.srcIp(), fixture.index());

        SimulationReport report = fixture.simulate(testCase, 0);

        List<LinkUtilization> lossyLinks = report.linkUtilizations().stream()
                .filter(utilization -> utilization.droppedPackets() > 0)
                .toList();
        assertEquals(1, lossyLinks.size(), "丢包必须唯一发生在财务部上行 trunk，瓶颈定位才不含糊");
        assertEquals(trunk.linkId(), lossyLinks.getFirst().linkId());
        assertTrue(utilizationOf(report, trunk.linkId()).utilization() > 0.9, "过载链路利用率应接近饱和");
    }

    @Test
    void scenarioC2DegradesLatencyWithoutLosingPackets() {
        Fixture fixture = fixture(spec(List.of(new InterconnectRule(DEPT_FIN, DEPT_DEV, List.of(), 20)), 20));
        TestCase testCase = fixture.caseStartingWith(BURST_CASE_PREFIX);
        Link trunk = sourceTrunk(fixture.plan(), testCase.srcIp(), fixture.index());
        assertEquals(TrafficPattern.BURST, testCase.pattern());
        assertEquals(1, testCase.parallelFlows());

        TraceOutcome logic = logicTrace(fixture, testCase);
        assertTrue(logic.connectivity().reachable(), "C2 前提：逻辑验证必须说通");

        SimulationReport report = fixture.simulate(testCase, 20);

        assertEquals(2000, report.totalSent());
        assertEquals(0, report.dropped(), "突发簇 400 包小于队列容量 500 包，不允许丢包");
        assertEquals(2000, report.delivered());
        assertEquals(1.0, report.deliveryRate(), TOLERANCE);
        assertEquals(trunk.linkId(), bottleneckOf(report, BottleneckReason.LATENCY_SLA).linkId());
        assertEquals(379 * SERVICE_TIME_MS,
                bottleneckOf(report, BottleneckReason.LATENCY_SLA).p95QueueDelayMs(), 0.01,
                "瓶颈链路 p95 排队时延按 nearest-rank 排序后取值：第 1900 个样本落在第 380 个取值");
        assertEquals(379 * SERVICE_TIME_MS + 2 * SERVICE_TIME_MS + 2 * PROPAGATION_MS,
                report.latency().p95Ms(), 0.01,
                "端到端 p95 必须把两条 trunk 的传输与传播时延都算进去");
        assertEquals(0, bottleneckOf(report, BottleneckReason.LATENCY_SLA).droppedPackets());
        assertTrue(utilizationOf(report, trunk.linkId()).utilization() < SimulationConstants.UTILIZATION_WARN_THRESHOLD,
                "C2 平均负载仅 20 Mbps，不允许被判高利用率");
        assertFalse(report.passed(), "端到端 p95 超 SLA 必须判不通过");
        assertEquals(1, errorsOf(report, IssueCategory.LATENCY).size());
    }

    @Test
    void sameSeedProducesIdenticalConclusion() {
        Fixture fixture = fixture(spec(twoSameDirectionDemands(), 0));
        TestCase testCase = fixture.caseStartingWith(CAPACITY_CASE_PREFIX);

        SimulationReport first = fixture.simulate(testCase, 0);
        SimulationReport second = fixture.simulate(testCase, 0);

        assertEquals(first.totalSent(), second.totalSent());
        assertEquals(first.delivered(), second.delivered());
        assertEquals(first.dropped(), second.dropped());
        assertEquals(first.deliveryRate(), second.deliveryRate(), TOLERANCE);
        assertEquals(first.latency().p95Ms(), second.latency().p95Ms(), TOLERANCE);
        assertEquals(first.bottlenecks(), second.bottlenecks());
        assertEquals(first.congestionEvents(), second.congestionEvents());
    }

    @Test
    void reportsRepresentativePathOfFirstDeliveredPacket() {
        Fixture fixture = fixture(spec(List.of(new InterconnectRule(DEPT_FIN, DEPT_DEV, List.of(), 20)), 20));
        TestCase testCase = fixture.caseStartingWith(BURST_CASE_PREFIX);

        SimulationReport report = fixture.simulate(testCase, 20);

        assertTrue(report.representativePath() != null && !report.representativePath().isEmpty(),
                "有成功送达包时必须保留一条真实转发路径供前端高亮");
        assertEquals(fixture.index().accessDeviceForHostIp(testCase.dstIp()),
                report.representativePath().getLast().device());
    }

    @Test
    void rejectsNonPositiveSimulationWindow() {
        Fixture fixture = fixture(spec(twoSameDirectionDemands(), 0));
        TestCase testCase = fixture.caseStartingWith(CAPACITY_CASE_PREFIX);

        assertThrows(IllegalArgumentException.class,
                () -> SimulationEngine.simulate(fixture.plan(), fixture.index(), testCase, SEED,
                        new SimulationSettings(0, MAX_FAILURE_DETAILS, 0)));
    }
}