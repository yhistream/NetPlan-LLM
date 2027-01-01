package com.guet.netplanllm.algorithm.simulation.testcase;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.plan.NetworkPlan;
import com.guet.netplanllm.algorithm.plan.PlanAssembler;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.simulation.TrafficPattern;
import com.guet.netplanllm.algorithm.topology.TopologyIndex;
import com.guet.netplanllm.algorithm.validation.connectivity.HopByHopTracer;
import com.guet.netplanllm.algorithm.validation.connectivity.TraceOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestCaseGeneratorTest {

    private static final int MAX_SUBNETS = 5;

    private static final double DELTA = 1e-9;

    private static Department dept(String name, int hosts, boolean internet) {
        return new Department(name, hosts, internet);
    }

    private static PortSpec port(String protocol, String dstPortRange) {
        return new PortSpec(protocol, dstPortRange);
    }

    private static InterconnectRule interconnect(String from, String to, List<PortSpec> ports, int bandwidthMbps) {
        return new InterconnectRule(from, to, ports, bandwidthMbps);
    }

    private static IsolationRule isolation(String from, String to, IsolationLevel level, List<PortSpec> ports) {
        return new IsolationRule(from, to, level, ports);
    }

    private static RequirementSpec spec(List<Department> departments, List<InterconnectRule> interconnects,
                                        List<IsolationRule> isolations, int maxLatencyMs, double factor) {
        return new RequirementSpec("测试需求", departments, interconnects, isolations,
                new NetworkConstraints("10.0.0.0/16", MAX_SUBNETS, Redundancy.NONE, maxLatencyMs, factor));
    }

    private static NetworkPlan plan(RequirementSpec spec) {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate(spec.constraints().addressPool(),
                spec.departments(), spec.constraints().maxSubnets());
        return PlanAssembler.assemble(spec, subnets, PlanSkeleton.empty());
    }

    private static TestCaseSet generate(RequirementSpec spec) {
        return TestCaseGenerator.generate(plan(spec), spec);
    }

    private static List<TestCase> casesStartingWith(TestCaseSet set, String prefix) {
        return set.cases().stream().filter(testCase -> testCase.caseId().startsWith(prefix)).toList();
    }

    private static SubnetAllocation subnetOf(RequirementSpec spec, String deptName) {
        return VlsmAllocator.allocate(spec.constraints().addressPool(), spec.departments(),
                        spec.constraints().maxSubnets()).stream()
                .filter(subnet -> subnet.deptName().equals(deptName))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void generatesOneIntraDeptCasePerDepartment() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(), 0, 1.25);

        TestCaseSet set = generate(spec);

        List<TestCase> intraCases = casesStartingWith(set, "TC-INTRA");
        assertEquals(2, set.cases().size());
        assertEquals(2, intraCases.size());
        SubnetAllocation research = subnetOf(spec, "研发部");
        TestCase researchCase = intraCases.getFirst();
        assertEquals("研发部", researchCase.srcDept());
        assertEquals("研发部", researchCase.dstDept());
        assertEquals(research.firstHostIp(), researchCase.srcIp());
        assertEquals(research.lastHostIp(), researchCase.dstIp());
        assertEquals("ip", researchCase.protocol());
        assertEquals(0, researchCase.dstPort());
        assertEquals(20, researchCase.packetCount());
        assertEquals(1000, researchCase.packetSizeBytes());
        assertEquals(0.0, researchCase.startTimeMs(), DELTA);
        assertEquals(8.0, researchCase.intervalMs(), DELTA);
        assertEquals(TrafficPattern.CONSTANT_RATE, researchCase.pattern());
        assertEquals(1, researchCase.parallelFlows());
        assertEquals(Expectation.SHOULD_REACH, researchCase.expectation());
    }

    @Test
    void generatesReachCasePerInterconnectPort() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部",
                        List.of(port("tcp", "443"), port("tcp", "8080-8090")), 0)),
                List.of(), 0, 1.25);

        List<TestCase> reachCases = casesStartingWith(generate(spec), "TC-REACH");

        assertEquals(2, reachCases.size());
        assertEquals("tcp", reachCases.get(0).protocol());
        assertEquals(443, reachCases.get(0).dstPort());
        assertEquals(8080, reachCases.get(1).dstPort());
        assertEquals(subnetOf(spec, "研发部").firstHostIp(), reachCases.get(0).srcIp());
        assertEquals(subnetOf(spec, "财务部").firstHostIp(), reachCases.get(0).dstIp());
        assertEquals(Expectation.SHOULD_REACH, reachCases.get(0).expectation());
    }

    @Test
    void generatesBlockCasesForDenyIsolation() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 0)),
                List.of(isolation("研发部", "财务部", IsolationLevel.DENY, List.of())), 0, 1.25);

        TestCaseSet set = generate(spec);
        List<TestCase> blockCases = casesStartingWith(set, "TC-BLOCK");

        assertEquals(1, blockCases.size());
        assertEquals(443, blockCases.getFirst().dstPort());
        assertEquals(Expectation.SHOULD_BLOCK, blockCases.getFirst().expectation());
        assertTrue(casesStartingWith(set, "TC-REACH").isEmpty());
    }

    @Test
    void generatesRestrictedReachAndBlockCases() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(isolation("研发部", "财务部", IsolationLevel.RESTRICTED,
                        List.of(port("tcp", "443"), port("tcp", "80")))), 0, 1.25);

        TestCaseSet set = generate(spec);

        List<TestCase> reachCases = casesStartingWith(set, "TC-REACH");
        List<TestCase> blockCases = casesStartingWith(set, "TC-BLOCK");
        assertEquals(2, reachCases.size());
        assertEquals(List.of(443, 80), reachCases.stream().map(TestCase::dstPort).toList());
        assertEquals(1, blockCases.size());
        assertEquals(1, blockCases.getFirst().dstPort());
        assertEquals(Expectation.SHOULD_BLOCK, blockCases.getFirst().expectation());
    }

    @Test
    void generatesInternetCaseTargetingExitDevice() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, true), dept("财务部", 50, false)),
                List.of(), List.of(), 0, 1.25);

        TestCaseSet set = generate(spec);

        List<TestCase> internetCases = casesStartingWith(set, "TC-NET");
        assertEquals(1, internetCases.size());
        SubnetAllocation exit = subnetOf(spec, VlsmAllocator.EXIT_SUBNET_ID);
        assertEquals(exit.firstHostIp(), internetCases.getFirst().dstIp());
        assertEquals(subnetOf(spec, "研发部").firstHostIp(), internetCases.getFirst().srcIp());
        assertEquals(Expectation.SHOULD_REACH, internetCases.getFirst().expectation());
    }

    @Test
    void skipsCapacityCasesUnderDefaultProvisioningFactor() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80)),
                List.of(), 0, NetworkConstraints.DEFAULT_LINK_PROVISIONING_FACTOR);

        TestCaseSet set = generate(spec);

        assertTrue(casesStartingWith(set, "TC-CAP").isEmpty());
    }

    @Test
    void generatesOverloadCapacityCaseForSameTupleParallelDemands() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80),
                        interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80)),
                List.of(), 0, 0.6);

        TestCaseSet set = generate(spec);

        List<TestCase> overloadCases = casesStartingWith(set, "TC-CAP-CR");
        assertEquals(2, overloadCases.size());
        for (TestCase testCase : overloadCases) {
            assertEquals(2, testCase.parallelFlows());
            assertEquals(TrafficPattern.CONSTANT_RATE, testCase.pattern());
            assertEquals(10000, testCase.packetCount());
            assertEquals(1000, testCase.packetSizeBytes());
            assertEquals(0.1, testCase.intervalMs(), DELTA);
            assertEquals(Expectation.SHOULD_REACH, testCase.expectation());
            assertTrue(testCase.purpose().contains("容量场景"));
        }
    }

    @Test
    void generatesBurstCapacityCaseWhenLatencySlaIsTight() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80)),
                List.of(), 10, NetworkConstraints.DEFAULT_LINK_PROVISIONING_FACTOR);

        TestCaseSet set = generate(spec);

        List<TestCase> burstCases = casesStartingWith(set, "TC-CAP-BURST");
        assertEquals(2, burstCases.size());
        for (TestCase testCase : burstCases) {
            assertEquals(TrafficPattern.BURST, testCase.pattern());
            assertEquals(0.2, testCase.burstIntensity(), DELTA);
            assertEquals(1, testCase.parallelFlows());
            assertEquals(2000, testCase.packetCount());
        }
    }

    @Test
    void skipsBurstCapacityCaseWhenLatencySlaIsLoose() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80)),
                List.of(), 100, NetworkConstraints.DEFAULT_LINK_PROVISIONING_FACTOR);

        TestCaseSet set = generate(spec);

        assertTrue(casesStartingWith(set, "TC-CAP").isEmpty());
    }

    @Test
    void recordsNonGeneratableOverloadFromDistinctFlowTuples() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80),
                        interconnect("研发部", "财务部", List.of(port("tcp", "80")), 80)),
                List.of(), 0, 0.6);

        TestCaseSet set = generate(spec);

        assertTrue(casesStartingWith(set, "TC-CAP").isEmpty());
        assertTrue(set.generatedFrom().contains("未生成容量用例"));
    }

    @Test
    void recordsCaseBoundFromDepartmentAndPortRuleCount() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 0)),
                List.of(), 0, 1.25);

        TestCaseSet set = generate(spec);

        assertTrue(set.generatedFrom().contains("用例规模上界 = 部门数² × 端口规则数 = 2² × 2 = 8"));
        assertTrue(set.generatedFrom().contains("完整保留"));
        assertEquals(3, set.cases().size());
    }

    @Test
    void keepsAllFunctionalCasesUnderDensePortRules() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, true), dept("财务部", 50, false),
                        dept("市场部", 30, false)),
                List.of(interconnect("研发部", "财务部",
                        List.of(port("tcp", "443"), port("tcp", "8080-8090"), port("udp", "53")), 0)),
                List.of(isolation("研发部", "市场部", IsolationLevel.RESTRICTED,
                                List.of(port("tcp", "443"), port("tcp", "80"), port("udp", "53"))),
                        isolation("财务部", "研发部", IsolationLevel.DENY, List.of())), 0, 1.25);

        TestCaseSet set = generate(spec);

        assertTrue(set.generatedFrom().contains("完整保留"));
        assertTrue(casesStartingWith(set, "TC-INTRA").size() <= 3);
        assertFalse(casesStartingWith(set, "TC-BLOCK").isEmpty());
        assertFalse(casesStartingWith(set, "TC-REACH").isEmpty());
        assertFalse(casesStartingWith(set, "TC-NET").isEmpty());
    }

    @Test
    void expectationsMatchLogicalValidation() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, true), dept("财务部", 50, false),
                        dept("市场部", 30, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 0)),
                List.of(isolation("财务部", "研发部", IsolationLevel.DENY, List.of()),
                        isolation("研发部", "市场部", IsolationLevel.RESTRICTED, List.of(port("tcp", "443")))),
                0, 1.25);

        NetworkPlan plan = plan(spec);
        TestCaseSet set = TestCaseGenerator.generate(plan, spec);
        TopologyIndex index = TopologyIndex.build(plan.topologyPlan(), plan.addressPlan().subnets());

        for (TestCase testCase : set.cases()) {
            TraceOutcome outcome = HopByHopTracer.trace(plan, index, testCase.caseId(), testCase.srcIp(),
                    testCase.dstIp(), testCase.protocol(), testCase.dstPort());
            boolean shouldReach = testCase.expectation() == Expectation.SHOULD_REACH;
            assertEquals(shouldReach, outcome.connectivity().reachable(), testCase.caseId());
        }
    }

    @Test
    void generateIsDeterministic() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, true), dept("财务部", 50, false)),
                List.of(interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80),
                        interconnect("研发部", "财务部", List.of(port("tcp", "443")), 80)),
                List.of(isolation("财务部", "研发部", IsolationLevel.DENY, List.of())), 10, 0.6);

        TestCaseSet first = generate(spec);
        TestCaseSet second = generate(spec);

        assertEquals(first, second);
        assertEquals(first.toString(), second.toString());
    }

    @Test
    void rejectsBurstPatternWithParallelFlows() {
        assertThrows(IllegalArgumentException.class, () -> new TestCase("TC-BAD", "研发部", "财务部",
                "10.0.0.2", "10.0.1.2", "ip", 0, 2000, 1000, 0.0, 0.1,
                TrafficPattern.BURST, 0.2, 2, Expectation.SHOULD_REACH, "非法并发突发用例"));
    }

    @Test
    void rejectsDuplicateCaseIdsInSet() {
        TestCase first = new TestCase("TC-DUP", "研发部", "财务部", "10.0.0.2", "10.0.1.2", "ip", 0,
                20, 1000, 0.0, 8.0, TrafficPattern.CONSTANT_RATE, 0.0, 1,
                Expectation.SHOULD_REACH, "重复编号用例");
        TestCase second = new TestCase("TC-DUP", "研发部", "财务部", "10.0.0.2", "10.0.1.2", "ip", 0,
                20, 1000, 0.0, 8.0, TrafficPattern.CONSTANT_RATE, 0.0, 1,
                Expectation.SHOULD_REACH, "重复编号用例");

        assertThrows(IllegalArgumentException.class,
                () -> new TestCaseSet(List.of(first, second), "测试生成"));
    }
}