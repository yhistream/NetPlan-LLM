package com.guet.netplanllm.architecture;

import com.guet.netplanllm.algorithm.simulation.SimulationEngine;
import com.guet.netplanllm.algorithm.simulation.model.LinkQueue;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.guet.netplanllm",
        importOptions = ImportOption.DoNotIncludeTests.class)
class LayeringArchitectureTest {

    private static final String ROOT = "com.guet.netplanllm";
    private static final String ALGORITHM = ROOT + ".algorithm";

    @ArchTest
    static final ArchRule algorithmHasNoFrameworkDependency = noClasses()
            .that().resideInAPackage(ALGORITHM + "..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "com.baomidou..",
                    "com.fasterxml.jackson..", "tools.jackson..")
            .because("algorithm 是纯算法内核，必须可脱离容器直接 new 并单测");

    @ArchTest
    static final ArchRule algorithmDoesNotDependOnOuterLayers = noClasses()
            .that().resideInAPackage(ALGORITHM + "..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + ".controller..", ROOT + ".service..", ROOT + ".mapper..",
                    ROOT + ".entity..", ROOT + ".dto..", ROOT + ".common..", ROOT + ".config..")
            .because("依赖方向单向：algorithm 不依赖任何外层包");

    @ArchTest
    static final ArchRule serviceDoesNotDependOnController = noClasses()
            .that().resideInAPackage(ROOT + ".service..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + ".controller..")
            .because("controller 依赖 service，反向不允许")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule mapperDoesNotDependOnUpperLayers = noClasses()
            .that().resideInAPackage(ROOT + ".mapper..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + ".service..", ROOT + ".controller..")
            .because("mapper 只被 service 调用，不反向依赖")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule algorithmClassesHaveOnlyFinalFields = classes()
            .that().resideInAPackage(ALGORITHM + "..")
            .and().areNotAssignableTo(LinkQueue.class)
            .and().areNotAssignableTo(SimulationEngine.class)
            .should().haveOnlyFinalFields()
            .because("algorithm 包模型一律不可变（record 或 static 常量）；"
                    + "例外只有两处引擎内部状态载体 LinkQueue 与 SimulationEngine，"
                    + "它们不进任何 record、不对外暴露");
}