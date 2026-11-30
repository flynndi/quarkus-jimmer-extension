package io.quarkiverse.jimmer.deployment.repo;

import io.quarkus.builder.item.MultiBuildItem;

public final class RepositoryEntityBuildItem extends MultiBuildItem {

    private final String repositoryClassName;

    private final String entityClassName;

    RepositoryEntityBuildItem(String repositoryClassName, String entityClassName) {
        this.repositoryClassName = repositoryClassName;
        this.entityClassName = entityClassName;
    }

    public String repositoryClassName() {
        return repositoryClassName;
    }

    public String entityClassName() {
        return entityClassName;
    }
}
