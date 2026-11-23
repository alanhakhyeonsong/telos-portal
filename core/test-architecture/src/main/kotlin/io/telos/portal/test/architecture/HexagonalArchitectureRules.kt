package io.telos.portal.test.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import org.junit.jupiter.api.Test

/**
 * 업무 모듈 공통 헥사고날 레이어·이름 규칙 (ADR 0018, design.md §3.11.5, telos-portal CLAUDE.md §3). 위반하면 빌드가 실패한다.
 * 업무 모듈은 시험 하나에서 이 클래스를 상속하고 기본 패키지만 넘긴다. 예: `class ArchitectureTest : HexagonalArchitectureRules("io.telos.portal.provisioner")`.
 * 빈 모듈은 만들지 않는다. 클래스가 없으면 규칙이 아무것도 검사하지 못한다.
 * ArchUnit JUnit 엔진 대신 코어 API 를 Jupiter 시험에서 부른다 (엔진과 JUnit Platform 버전을 묶지 않으려고).
 * 아직 클래스가 없는 패키지(adapter, port.outbound, service)는 빈 규칙을 허용한다. 클래스가 생기면 그대로 검사된다.
 */
abstract class HexagonalArchitectureRules(
    private val base: String,
) {
    private val classes: JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(ImportOption.DoNotIncludeJars())
            .importPackages(base)

    private fun ArchRule.verify() = check(classes)

    @Test
    fun `application 은 adapter 를 참조하지 않는다`() =
        noClasses()
            .that()
            .resideInAPackage(application)
            .should()
            .dependOnClassesThat()
            .resideInAPackage(adapter)
            .allowEmptyShould(true)
            .verify()

    @Test
    fun `domain 은 application 과 adapter 를 참조하지 않는다`() =
        noClasses()
            .that()
            .resideInAPackage(domain)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(application, adapter)
            .verify()

    @Test
    fun `domain 은 Spring 과 JPA 를 import 하지 않는다`() =
        noClasses()
            .that()
            .resideInAPackage(domain)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta.persistence..")
            .verify()

    @Test
    fun `레이어 방향은 adapter 에서 application 에서 domain 이다`() =
        layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Adapter")
            .definedBy(adapter)
            .layer("Application")
            .definedBy(application)
            .layer("Domain")
            .definedBy(domain)
            .whereLayer("Adapter")
            .mayNotBeAccessedByAnyLayer()
            .whereLayer("Application")
            .mayOnlyBeAccessedByLayers("Adapter")
            .whereLayer("Domain")
            .mayOnlyBeAccessedByLayers("Adapter", "Application")
            .withOptionalLayers(true)
            .verify()

    @Test
    fun `inbound 의 인터페이스는 InPort 로 끝난다`() =
        classes()
            .that()
            .resideInAPackage("$base.application..port.inbound..")
            .and()
            .areInterfaces()
            .should()
            .haveSimpleNameEndingWith("InPort")
            .verify()

    @Test
    fun `outbound 의 인터페이스는 OutPort 로 끝나고 inbound 를 참조하지 않는다`() {
        classes()
            .that()
            .resideInAPackage("$base.application..port.outbound..")
            .and()
            .areInterfaces()
            .should()
            .haveSimpleNameEndingWith("OutPort")
            .allowEmptyShould(true)
            .verify()
        noClasses()
            .that()
            .resideInAPackage("$base.application..port.outbound..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("$base.application..port.inbound..")
            .allowEmptyShould(true)
            .verify()
    }

    @Test
    fun `service 패키지의 공개 최상위 클래스는 UseCase 로 끝난다`() =
        classes()
            .that()
            .resideInAPackage("$base.application..service")
            .and()
            .arePublic()
            .and()
            .areTopLevelClasses()
            .should()
            .haveSimpleNameEndingWith("UseCase")
            .allowEmptyShould(true)
            .verify()

    @Test
    fun `포트와 포트 모델은 기능 하위 패키지에 둔다`() =
        noClasses()
            .should()
            .resideInAnyPackage("$base.application.port.inbound", "$base.application.port.outbound")
            .because("포트는 port.<방향>.<기능> 에 두고, 그 포트가 주고받는 모델도 같은 패키지에 둔다")
            .verify()

    @Test
    fun `대조 단계는 service step 패키지에 둔다`() =
        classes()
            .that()
            .haveSimpleNameEndingWith("Step")
            .and()
            .areTopLevelClasses()
            .and()
            .resideInAPackage("$base.application..")
            .should()
            .resideInAPackage("$base.application.service.step")
            .allowEmptyShould(true)
            .verify()

    // ---------------------------------------------------------------- 의존성 주입 (telos-portal CLAUDE.md §3)
    // 유스케이스와 나가는 어댑터는 스테레오타입으로 등록하고, 쓰는 쪽은 생성자에서 포트 인터페이스로 받는다.
    // 구현 클래스를 직접 만들거나 주입받으면(수동 @Bean 조립 포함) 포트 경계가 컨테이너에서 무너진다

    private val useCaseImpl =
        object : DescribedPredicate<JavaClass>("UseCase 구현") {
            override fun test(c: JavaClass) =
                !c.isInterface && c.packageName == "$base.application.service" && c.simpleName.endsWith("UseCase")
        }

    private val outPortImpl =
        object : DescribedPredicate<JavaClass>("OutPort 구현") {
            override fun test(c: JavaClass) =
                !c.isInterface && c.allRawInterfaces.any { it.packageName.startsWith("$base.application.port.outbound") }
        }

    private fun topLevel(c: JavaClass): String = generateSequence(c) { it.enclosingClass.orElse(null) }.last().name

    @Test
    fun `UseCase 는 Service 로 등록하고 InPort 를 구현한다`() =
        classes()
            .that(useCaseImpl)
            .should()
            .beAnnotatedWith("org.springframework.stereotype.Service")
            .andShould(
                object : ArchCondition<JavaClass>("InPort 를 구현한다") {
                    override fun check(
                        item: JavaClass,
                        events: ConditionEvents,
                    ) {
                        if (item.allRawInterfaces.none { it.packageName.startsWith("$base.application.port.inbound") }) {
                            events.add(SimpleConditionEvent.violated(item, "${item.name} 가 InPort 를 구현하지 않는다"))
                        }
                    }
                },
            ).allowEmptyShould(true)
            .verify()

    @Test
    fun `OutPort 구현은 adapter 에 두고 Component 계열로 등록한다`() =
        classes()
            .that(outPortImpl)
            .should()
            .resideInAPackage(adapter)
            .andShould()
            .beMetaAnnotatedWith("org.springframework.stereotype.Component")
            .allowEmptyShould(true)
            .verify()

    @Test
    fun `UseCase 와 OutPort 구현 클래스를 직접 만들거나 주입받지 않는다`() =
        classes()
            .should(
                object : ArchCondition<JavaClass>("UseCase·OutPort 구현 대신 포트 인터페이스에 의존한다") {
                    override fun check(
                        item: JavaClass,
                        events: ConditionEvents,
                    ) {
                        item.directDependenciesFromSelf
                            .filter { d ->
                                (useCaseImpl.test(d.targetClass) || outPortImpl.test(d.targetClass)) &&
                                    topLevel(d.targetClass) != topLevel(item)
                            }.forEach { events.add(SimpleConditionEvent.violated(it, it.description)) }
                    }
                },
            ).verify()

    @Test
    fun `필드 주입을 쓰지 않는다 (생성자 주입)`() =
        noFields()
            .should()
            .beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
            .verify()

    @Test
    fun `domain 예외는 DomainException 을 상속한다`() =
        classes()
            .that()
            .resideInAPackage(domain)
            .and()
            .areAssignableTo(Throwable::class.java)
            .should()
            .beAssignableTo("$base.domain.exception.DomainException")
            .verify()

    @Test
    fun `패키지 순환이 없다`() =
        slices()
            .matching("$base.(*)..")
            .should()
            .beFreeOfCycles()
            .verify()

    private val adapter get() = "$base.adapter.."
    private val application get() = "$base.application.."
    private val domain get() = "$base.domain.."
}
