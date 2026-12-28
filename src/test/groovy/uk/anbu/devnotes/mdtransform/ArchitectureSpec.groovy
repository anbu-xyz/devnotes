package uk.anbu.devnotes.mdtransform

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import spock.lang.Shared
import spock.lang.Specification

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

class ArchitectureSpec extends Specification {

    @Shared
    def production = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("uk.anbu.devnotes.mdtransform")

    def "the package depends only on itself and the libraries a transformation needs"() {
        expect:
        !production.isEmpty()
        classes().should().onlyDependOnClassesThat().resideInAnyPackage(
                "uk.anbu.devnotes.mdtransform..", "java..", "lombok..", "org.slf4j..", "org.commonmark..",
                "com.fasterxml.jackson..", "j2html..")
                .check(production)
    }

    def "the package does not reach a database"() {
        expect:
        noClasses().should().dependOnClassesThat().resideInAnyPackage("java.sql..", "javax.sql..")
                .check(production)
    }
}
