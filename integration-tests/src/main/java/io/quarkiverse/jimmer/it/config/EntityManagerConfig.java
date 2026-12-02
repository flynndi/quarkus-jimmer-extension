package io.quarkiverse.jimmer.it.config;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.runtime.EntityManager;

import io.quarkiverse.jimmer.it.entity.Author;
import io.quarkiverse.jimmer.it.entity.Book;
import io.quarkiverse.jimmer.it.entity.BookStore;
import io.quarkiverse.jimmer.it.entity.TreeNode;
import io.quarkiverse.jimmer.it.entity.UserRole;
import io.quarkus.agroal.DataSource;

@Singleton
public class EntityManagerConfig {

    @Produces
    @Singleton
    EntityManager defaultEntities() {
        return new EntityManager(Book.class, BookStore.class, Author.class, TreeNode.class);
    }

    @Produces
    @Singleton
    @DataSource(Constant.DATASOURCE2)
    EntityManager db2Entities() {
        return new EntityManager(UserRole.class);
    }
}
