package io.quarkiverse.jimmer.deployment.repo;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.inject.Singleton;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Type;

import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.Enabled;
import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.JavaEnabled;
import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.KotlinEnabled;
import io.quarkiverse.jimmer.runtime.repo.support.AbstractJavaRepository;
import io.quarkiverse.jimmer.runtime.repo.support.AbstractKotlinRepository;
import io.quarkiverse.jimmer.runtime.repo.support.RepoOperationsData;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.util.JandexUtil;

@BuildSteps(onlyIf = Enabled.class)
final class JimmerRepoProcessor {

    // Application-owned repository classes need entity metadata, not a generated implementation.
    @BuildStep(onlyIf = JavaEnabled.class)
    void analyzeJavaRepository(CombinedIndexBuildItem combinedIndex,
            BuildProducer<UnremovableBeanBuildItem> unremovableBeanProducer,
            BuildProducer<RepositoryEntityBuildItem> repositories) {
        collectRepositories(DotName.createSimple(AbstractJavaRepository.class), combinedIndex, unremovableBeanProducer,
                repositories);
    }

    @BuildStep(onlyIf = KotlinEnabled.class)
    void analyzeKotlinRepository(CombinedIndexBuildItem combinedIndex,
            BuildProducer<UnremovableBeanBuildItem> unremovableBeanProducer,
            BuildProducer<RepositoryEntityBuildItem> repositories) {
        collectRepositories(DotName.createSimple(AbstractKotlinRepository.class), combinedIndex, unremovableBeanProducer,
                repositories);
    }

    private static void collectRepositories(DotName baseRepository, CombinedIndexBuildItem combinedIndex,
            BuildProducer<UnremovableBeanBuildItem> unremovableBeanProducer,
            BuildProducer<RepositoryEntityBuildItem> repositories) {
        for (ClassInfo repositoryBean : combinedIndex.getIndex().getAllKnownSubclasses(baseRepository)) {
            unremovableBeanProducer.produce(UnremovableBeanBuildItem.beanTypes(repositoryBean.name()));
            List<Type> typeParameters = JandexUtil.resolveTypeParameters(repositoryBean.name(), baseRepository,
                    combinedIndex.getComputingIndex());
            repositories.produce(new RepositoryEntityBuildItem(repositoryBean.name().toString(),
                    typeParameters.getFirst().name().toString()));
        }
    }

    @BuildStep
    SyntheticBeanBuildItem registerRepositoryEntities(ServiceRegistrar services, List<RepositoryEntityBuildItem> repositories) {
        Map<String, String> entityClassNames = repositories.stream().collect(Collectors.toUnmodifiableMap(
                RepositoryEntityBuildItem::repositoryClassName, RepositoryEntityBuildItem::entityClassName));
        services.forService(RepoOperationsData.class)
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> new RepoOperationsData(entityClassNames));
        return SyntheticBeanBuildItem.configure(RepoOperationsData.class)
                .serviceValue(RepoOperationsData.class)
                .scope(Singleton.class)
                .unremovable()
                .done();
    }
}
