package io.quarkiverse.jimmer.it.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import jakarta.inject.Inject;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.CacheDisableConfig;
import org.junit.jupiter.api.Test;

import io.quarkiverse.jimmer.it.config.TenantFilter;
import io.quarkiverse.jimmer.it.entity.Book;
import io.quarkiverse.jimmer.it.entity.BookFetcher;
import io.quarkiverse.jimmer.it.entity.BookStoreFetcher;
import io.quarkiverse.jimmer.it.entity.BookTable;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class BookStoreResolverTest {

    @Inject
    JSqlClient sql;

    @Test
    void tenantFilterControlsWhichEditionsAreVisible() {
        JSqlClient allTenants = sql.filters(filters -> filters.disableByTypes(TenantFilter.class));
        assertEquals(List.of(1, 3), learningGraphqlEditions(sql));
        assertEquals(List.of(1, 2, 3), learningGraphqlEditions(allTenants));
    }

    private static List<Integer> learningGraphqlEditions(JSqlClient client) {
        var book = BookTable.$;
        return client.createQuery(book)
                .where(book.name().eq("Learning GraphQL"))
                .orderBy(book.edition())
                .select(book.edition())
                .execute();
    }

    @Test
    void resolvesAveragePriceAndNewestBooksForBothStores() {
        var stores = sql.caches(CacheDisableConfig::disableAll).findMapByIds(
                BookStoreFetcher.$.avgPrice().newestBooks(BookFetcher.$.tenant()), List.of(1L, 2L));

        assertEquals(Set.of(1L, 2L), stores.keySet());
        var oreilly = stores.get(1L);
        var manning = stores.get(2L);
        assertEquals(0, new BigDecimal("53.10").compareTo(oreilly.avgPrice()));
        assertEquals(0, new BigDecimal("81.00").compareTo(manning.avgPrice()));
        assertEquals(List.of(3L, 5L, 9L), oreilly.newestBooks().stream().map(Book::id).sorted().toList());
        assertEquals(List.of(11L), manning.newestBooks().stream().map(Book::id).toList());
        assertEquals("a", manning.newestBooks().get(0).tenant());
    }
}
