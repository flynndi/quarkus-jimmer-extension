package io.quarkiverse.jimmer.deployment.cfg;

import java.util.List;
import java.util.Set;

import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.Enabled;
import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;
import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig.Language;
import io.quarkiverse.jimmer.runtime.cfg.JimmerConfigValidator;
import io.quarkiverse.jimmer.runtime.cfg.JimmerRuntimeConfig;
import io.quarkus.agroal.spi.JdbcDataSourceBuildItem;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.deployment.SyntheticBeansRuntimeInitBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem.ValidationErrorBuildItem;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.runtime.configuration.ConfigurationException;

final class JimmerConfigProcessor {

    @BuildStep
    ValidationErrorBuildItem validateBuildTime(JimmerBuildTimeConfig config) {
        try {
            JimmerConfigValidator.validateBuildTime(config);
            if (config.enabled() && config.language() == Language.KOTLIN
                    && !QuarkusClassLoader.isClassPresentAtRuntime("org.babyfish.jimmer.sql.kt.KSqlClient")) {
                throw new ConfigurationException(
                        "quarkus.jimmer.language=kotlin requires org.babyfish.jimmer:jimmer-sql-kotlin. "
                                + "Add it using the same version as the extension's Jimmer dependencies.",
                        Set.of("quarkus.jimmer.language"));
            }
            return null;
        } catch (ConfigurationException ex) {
            return new ValidationErrorBuildItem(ex);
        }
    }

    @BuildStep(onlyIf = Enabled.class)
    void validateRuntime(ServiceRegistrar serviceRegistrar, List<JdbcDataSourceBuildItem> dataSources) {
        var names = dataSources.stream().map(JdbcDataSourceBuildItem::getName).sorted().toList();
        serviceRegistrar.forService(JimmerDataSourceActivation.class.getName())
                .atPhase(Phase.DATA)
                .after(ArcContainer.class)
                .require(JimmerRuntimeConfig.class)
                .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                .onStart((ctx, config) -> JimmerConfigValidator.validateRuntime(config, names));
    }
}
