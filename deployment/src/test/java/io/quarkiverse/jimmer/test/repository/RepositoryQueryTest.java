package io.quarkiverse.jimmer.test.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.ImmutableObjects;
import org.babyfish.jimmer.Input;
import org.babyfish.jimmer.Page;
import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.ast.mutation.AssociatedSaveMode;
import org.babyfish.jimmer.sql.ast.mutation.SaveMode;
import org.babyfish.jimmer.sql.exception.SaveException;
import org.babyfish.jimmer.sql.fetcher.Fetcher;
import org.babyfish.jimmer.sql.runtime.ExceptionTranslator;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import io.quarkiverse.jimmer.runtime.repo.support.AbstractJavaRepository;
import io.quarkiverse.jimmer.runtime.repository.DynamicParam;
import io.quarkiverse.jimmer.runtime.repository.JRepository;
import io.quarkiverse.jimmer.runtime.repository.common.Sort;
import io.quarkiverse.jimmer.runtime.repository.support.Pagination;
import io.quarkiverse.jimmer.test.repository.model.Author;
import io.quarkiverse.jimmer.test.repository.model.AuthorFetcher;
import io.quarkiverse.jimmer.test.repository.model.Book;
import io.quarkiverse.jimmer.test.repository.model.BookDraft;
import io.quarkiverse.jimmer.test.repository.model.BookFetcher;
import io.quarkiverse.jimmer.test.repository.model.BookStore;
import io.quarkiverse.jimmer.test.repository.model.BookStoreFetcher;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;

@SuppressWarnings("deprecation")
class RepositoryQueryTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addPackage(Book.class.getPackage())
                    .addClasses(CurrentBooks.class, LegacyBooks.class, BookNameExceptionTranslator.class,
                            DuplicateBookTranslator.class)
                    .addAsResource(new StringAsset(String.join("\n", Book.class.getName(), BookStore.class.getName(),
                            Author.class.getName()) + "\n"), "META-INF/jimmer/entities"))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:repository-queries;DB_CLOSE_DELAY=-1");

    @Inject
    LegacyBooks legacy;

    @Inject
    CurrentBooks current;

    @Inject
    DataSource dataSource;

    @BeforeEach
    void prepareData() throws SQLException {
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement
                    .execute("create table if not exists REPOSITORY_STORE (ID bigint primary key, NAME varchar(100) not null)");
            statement.execute("create table if not exists REPOSITORY_BOOK (ID bigint primary key, NAME varchar(100) not null, "
                    + "EDITION int not null, PRICE decimal(10, 2) not null, STORE_ID bigint)");
            statement.execute("create table if not exists REPOSITORY_AUTHOR (ID bigint primary key, FIRST_NAME varchar(100))");
            statement.execute("create table if not exists REPOSITORY_BOOK_AUTHOR "
                    + "(BOOK_ID bigint, AUTHOR_ID bigint, primary key (BOOK_ID, AUTHOR_ID))");
            statement.executeUpdate("delete from REPOSITORY_BOOK_AUTHOR");
            statement.executeUpdate("delete from REPOSITORY_AUTHOR");
            statement.executeUpdate("delete from REPOSITORY_BOOK");
            statement.executeUpdate("delete from REPOSITORY_STORE");
            statement.executeUpdate("insert into REPOSITORY_STORE values (1, 'Manning'), (2, 'Other')");
            statement.executeUpdate("insert into REPOSITORY_BOOK values "
                    + "(1, 'Alpha', 1, 50, 1), (2, 'Alpha', 2, 60, 1), (3, 'alpha', 3, 70, 1), "
                    + "(4, 'Beta', 1, 80, 1), (5, 'Elsewhere', 1, 90, 2), (6, 'Unassigned', 1, 100, null)");
        }
    }

    @Test
    void combinesScalarPredicatesAndUsesTheSuppliedFetcher() {
        Book book = legacy.findByNameAndEditionAndPrice("Alpha", 1, new BigDecimal("50"),
                BookFetcher.$.allScalarFields().store(BookStoreFetcher.$.name()));

        assertEquals(1L, book.id());
        assertEquals("Alpha", book.name());
        assertEquals(1, book.edition());
        assertEquals(new BigDecimal("50.00"), book.price());
        assertEquals("Manning", book.store().name());
    }

    @Test
    void generatedRepositoryDoesNotLookUpOrReparseDerivedMethods() throws IOException {
        Class<?> implementation = legacy.getClass();
        String resource = "/" + implementation.getName().replace('.', '/') + ".class";
        var generated = new ClassNode();
        try (var input = implementation.getResourceAsStream(resource)) {
            assertNotNull(input, resource);
            new ClassReader(input).accept(generated, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assertEquals(Opcodes.V21, generated.version);
        assertTrue(generated.methods.stream().anyMatch(method -> method.name.equals("deleteByNameNotLike")));
        for (var method : generated.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    assertFalse(call.owner.equals("java/lang/Class")
                            && (call.name.equals("getMethod") || call.name.equals("getDeclaredMethod")),
                            method.name + " looks up a repository method");
                    assertFalse(call.owner.equals("io/quarkiverse/jimmer/runtime/repository/parser/QueryMethod")
                            && call.name.equals("of"), method.name + " parses a repository method");
                }
            }
        }
    }

    @Test
    void derivedListsHonorTheFetcherSelection() {
        List<Book> books = legacy.findByNameLike("Alpha", BookFetcher.$.name());

        assertEquals(Set.of(1L, 2L), books.stream().map(Book::id).collect(Collectors.toSet()));
        assertEquals(2, books.size());
        for (Book book : books) {
            assertEquals("Alpha", book.name());
            assertFalse(ImmutableObjects.isLoaded(book, "price"));
        }
    }

    @Test
    void javaDefaultMethodCallsThePagedOverload() {
        Page<Book> page = legacy.firstPageByName("Alpha", 1);
        assertEquals(1, page.getRows().size());
        assertEquals("Alpha", page.getRows().getFirst().name());
        assertEquals(2, page.getTotalRowCount());
    }

    @Test
    void resolvesAssociationIdsInDerivedQueries() {
        List<Book> books = legacy.findByStoreId(1L, BookFetcher.$.allTableFields());

        assertEquals(Set.of(1L, 2L, 3L, 4L), books.stream().map(Book::id).collect(Collectors.toSet()));
        assertEquals(4, books.size());
        assertTrue(books.stream().allMatch(book -> Long.valueOf(1L).equals(book.storeId())));
    }

    @Test
    void derivedPagesKeepOrderingTotalsAndFetcherSelection() {
        Page<Book> page = legacy.findByNameLikeOrderByNameAscIdAsc("a", Pagination.of(1, 2), BookFetcher.$.name());

        assertEquals(List.of(4L, 6L), page.getRows().stream().map(Book::id).toList());
        assertEquals(List.of("Beta", "Unassigned"), page.getRows().stream().map(Book::name).toList());
        assertEquals(5, page.getTotalRowCount());
        assertEquals(3, page.getTotalPageCount());
        assertTrue(page.getRows().stream().noneMatch(book -> ImmutableObjects.isLoaded(book, "price")));
    }

    @Test
    void projectsDistinctNamesWithALimitAndASortBetweenRangeParameters() {
        Sort byName = Sort.by("name");
        assertEquals(List.of("Alpha", "Beta"), legacy.findDistinctTop2NameByPriceBetween(
                new BigDecimal("50"), byName, new BigDecimal("80")));
        assertEquals(List.of("Elsewhere", "Unassigned"), legacy.findDistinctTop2NameByPriceBetween(
                new BigDecimal("90"), byName, null));
    }

    @Test
    void preservesOptionalAndPrimitiveResultTypes() {
        assertEquals(Optional.of("Alpha"), legacy.findNameById(1L));
        assertEquals(Optional.empty(), legacy.findNameById(99L));
        assertEquals(2, legacy.countByName("Alpha"));
        assertEquals(4L, legacy.countByStoreName("Manning"));
        assertTrue(legacy.existsByEdition(3));
        assertFalse(legacy.existsByEdition(4));
    }

    @Test
    void combinesIgnoreCaseWithAssociationFiltersAndDescendingEditions() {
        Page<Book> page = legacy.findByNameLikeIgnoreCaseAndStoreNameOrderByNameAscEditionDesc(
                Pagination.of(0, 10), BookFetcher.$.allTableFields(), "ALPHA", "Manning");

        assertEquals(List.of(2L, 1L, 3L), page.getRows().stream().map(Book::id).toList());
        assertEquals(List.of(2, 1, 3), page.getRows().stream().map(Book::edition).toList());
        assertEquals(3, page.getTotalRowCount());
        assertEquals(1, page.getTotalPageCount());
    }

    @Test
    void skipsOnlyTheDynamicNullPredicate() {
        Page<Book> page = legacy.findByNameLikeIgnoreCaseAndStoreNameOrderByNameAscEditionDesc(
                Pagination.of(0, 10), null, null, "Manning");

        assertEquals(List.of(2L, 1L, 4L, 3L), page.getRows().stream().map(Book::id).toList());
        assertEquals(4, page.getTotalRowCount());
        assertEquals(1, page.getTotalPageCount());
    }

    @Test
    void rejectsNullForANonDynamicParameterEvenWhenItIsNullable() {
        NullPointerException exception = assertThrows(NullPointerException.class,
                () -> legacy.findByNameLikeIgnoreCaseAndStoreNameOrderByNameAscEditionDesc(
                        Pagination.of(0, 10), null, null, null));

        assertTrue(exception.getMessage().contains("parameters[3]"));
        assertTrue(exception.getMessage().contains("@" + DynamicParam.class.getName()));
    }

    @Test
    void rejectsDerivedDeletesWhenAllConditionsAreOmitted() {
        QuarkusTransaction.requiringNew().run(() -> {
            var failure = assertThrows(IllegalArgumentException.class, () -> legacy.deleteByNameNotLike(""));
            assertTrue(failure.getMessage().contains("deleteByNameNotLike"));
            assertThrows(IllegalArgumentException.class, () -> legacy.deleteByName(null));
            assertThrows(IllegalArgumentException.class, () -> legacy.deleteByNameNotLikeOrEdition("", null));
        });
        assertEquals(6, legacy.count());
    }

    @Test
    void derivedDeleteUsesTheRemainingCondition() {
        QuarkusTransaction.requiringNew().run(() -> assertEquals(1, legacy.deleteByNameNotLikeOrEdition("", 2)));
        assertTrue(legacy.findById(2L).isEmpty());
        assertEquals(5, legacy.count());
    }

    @Test
    void allowsExplicitDeleteAll() {
        QuarkusTransaction.requiringNew().run(legacy::deleteAll);
        assertEquals(0, legacy.count());
    }

    @Test
    void applicationRepositoriesCanUseTheirProtectedSqlClient() {
        Book book = current.findWithSql(1L);

        assertEquals(1L, book.id());
        assertEquals("Alpha", book.name());
    }

    @Test
    void saveCommandsRemainDeferredUntilExecutedInATransaction() {
        Book first = BookDraft.$.produce(draft -> draft.setId(1L).setName("Current"));
        Book second = BookDraft.$.produce(draft -> draft.setId(2L).setName("Legacy"));
        var currentCommand = current.saveCommand(first).setMode(SaveMode.UPDATE_ONLY);
        var legacyCommand = legacy.saveCommand(second).setMode(SaveMode.UPDATE_ONLY);

        assertEquals("Alpha", current.findById(1L).name());
        assertEquals("Alpha", legacy.findById(2L).orElseThrow().name());
        QuarkusTransaction.requiringNew().run(() -> {
            assertEquals("Current", currentCommand.execute().getModifiedEntity().name());
            assertEquals("Legacy", legacyCommand.execute().getModifiedEntity().name());
        });
        assertEquals("Current", current.findById(1L).name());
        assertEquals("Legacy", legacy.findById(2L).orElseThrow().name());
        assertEquals(new BigDecimal("50.00"), current.findById(1L).price());
        assertEquals(2, legacy.findById(2L).orElseThrow().edition());
    }

    @Test
    void mergingAndAppendingAuthorsPreserveExistingLinksAndRespectExistingAuthorValues() throws SQLException {
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("insert into REPOSITORY_AUTHOR values (1, 'Kept'), (2, 'Original')");
            statement.executeUpdate("insert into REPOSITORY_BOOK_AUTHOR values (1, 1), (1, 2)");
        }
        Book book = legacy.findById(1L).orElseThrow();
        Input<Book> merge = () -> BookDraft.$.produce(book, draft -> draft
                .addIntoAuthors(author -> author.setId(2L).setFirstName("Updated"))
                .addIntoAuthors(author -> author.setId(3L).setFirstName("Merged")));
        Book append = BookDraft.$.produce(book, draft -> draft
                .addIntoAuthors(author -> author.setId(2L).setFirstName("Ignored"))
                .addIntoAuthors(author -> author.setId(4L).setFirstName("Appended")));
        QuarkusTransaction.requiringNew().run(() -> {
            legacy.save(merge, AssociatedSaveMode.MERGE);
            legacy.save(append, AssociatedSaveMode.APPEND_IF_ABSENT);
        });

        Book stored = legacy.findById(1L, BookFetcher.$.authors(AuthorFetcher.$.firstName())).orElseThrow();
        assertEquals(Map.of(1L, "Kept", 2L, "Updated", 3L, "Merged", 4L, "Appended"),
                stored.authors().stream().collect(Collectors.toMap(Author::id, Author::firstName)));
    }

    @Test
    void translatesSqlExceptionFromFailedSave() {
        Book book = BookDraft.$.produce(draft -> draft.setId(1L).setName("x".repeat(101)));
        QuarkusTransaction.requiringNew().run(() -> {
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> current.saveCommand(book).setMode(SaveMode.UPDATE_ONLY).execute());
            assertEquals("Book name is too long", failure.getMessage());
            assertEquals("22001", assertInstanceOf(SQLException.class, failure.getCause()).getSQLState());
        });
    }

    @Test
    void translatesDuplicateInsertWithRawProducer() {
        Book book = current.findById(1L);
        QuarkusTransaction.requiringNew().run(() -> {
            var failure = assertThrows(IllegalStateException.class,
                    () -> current.saveCommand(book).setMode(SaveMode.INSERT_ONLY).execute());
            assertEquals("Book already exists", failure.getMessage());
            assertInstanceOf(SaveException.NotUnique.class, failure.getCause());
        });
    }

    @ApplicationScoped
    public static class BookNameExceptionTranslator implements ExceptionTranslator<SQLException> {
        @Produces
        @SuppressWarnings("rawtypes")
        static ExceptionTranslator duplicateBookTranslator() {
            return new DuplicateBookTranslator();
        }

        @Override
        public Exception translate(SQLException exception, Args args) {
            if ("22001".equals(exception.getSQLState())) {
                return new IllegalArgumentException("Book name is too long", exception);
            }
            return null;
        }
    }

    public static class DuplicateBookTranslator implements ExceptionTranslator<SaveException.NotUnique> {
        @Override
        public Exception translate(SaveException.NotUnique exception, Args args) {
            return new IllegalStateException("Book already exists", exception);
        }
    }

    public interface LegacyBooks extends JRepository<Book, Long> {
        List<String> findDistinctTop2NameByPriceBetween(BigDecimal min, Sort sort, @DynamicParam @Nullable BigDecimal max);

        Optional<String> findNameById(long id);

        int countByName(String name);

        long countByStoreName(String storeName);

        boolean existsByEdition(int edition);

        int deleteByNameNotLike(String name);

        void deleteByName(@DynamicParam @Nullable String name);

        int deleteByNameNotLikeOrEdition(String name, @DynamicParam @Nullable Integer edition);

        Book findByNameAndEditionAndPrice(String name, int edition, BigDecimal price, Fetcher<Book> fetcher);

        List<Book> findByNameLike(String name, Fetcher<Book> fetcher);

        Page<Book> findByNameLike(String name, Pagination pagination);

        default Page<Book> firstPageByName(String name, int size) {
            return findByNameLike(name, Pagination.of(0, size));
        }

        List<Book> findByStoreId(Long storeId, Fetcher<Book> fetcher);

        Page<Book> findByNameLikeOrderByNameAscIdAsc(String name, Pagination pagination, Fetcher<Book> fetcher);

        Page<Book> findByNameLikeIgnoreCaseAndStoreNameOrderByNameAscEditionDesc(Pagination pagination,
                @Nullable Fetcher<Book> fetcher, @DynamicParam @Nullable String name, @Nullable String storeName);
    }

    @Singleton
    public static class CurrentBooks extends AbstractJavaRepository<Book, Long> {
        public CurrentBooks(JSqlClient sql) {
            super(sql);
        }

        Book findWithSql(long id) {
            return sql.findById(Book.class, id);
        }
    }
}
