package io.quarkiverse.jimmer.test.repository.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.ast.LikeMode;
import org.babyfish.jimmer.sql.ast.query.OrderMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkiverse.jimmer.runtime.repository.parser.AndPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Context;
import io.quarkiverse.jimmer.runtime.repository.parser.OrPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Predicate;
import io.quarkiverse.jimmer.runtime.repository.parser.PropPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Query;
import io.quarkiverse.jimmer.runtime.repository.parser.Source;
import io.quarkiverse.jimmer.test.model.ParserEntity;
import io.quarkiverse.jimmer.test.repository.model.Book;

class QueryParserTest {

    @Test
    void findsByNameWithoutProjectionOrOrdering() {
        Query query = parse("findByName");
        assertFind(query, Integer.MAX_VALUE, false);
        assertNull(query.getSelectedPath());
        assertProperty(query.getPredicate(), "name", PropPredicate.Op.EQ, false, LikeMode.EXACT);
        assertTrue(query.getOrders().isEmpty());
    }

    @Test
    void defaultsToAscendingOrderWithoutAPredicate() {
        Query query = parse("findOrderByName");
        assertFind(query, Integer.MAX_VALUE, false);
        assertNull(query.getSelectedPath());
        assertNull(query.getPredicate());
        assertEquals(1, query.getOrders().size());
        assertOrder(query.getOrders().get(0), "name", OrderMode.ASC);
    }

    @ParameterizedTest
    @CsvSource({
            "findStoreNameByName, false, 2147483647",
            "findDistinctStoreNameByName, true, 2147483647",
            "findStoreNameDistinctByName, true, 2147483647",
            "findDistinctStoreNameTop10ByName, true, 10",
            "findStoreNameDistinctTop10ByName, true, 10",
            "findStoreNameTop10DistinctByName, true, 10",
            "findTop10StoreNameDistinctByName, true, 10",
            "findTop10DistinctStoreNameByName, true, 10",
            "findDistinctTop10StoreNameByName, true, 10"
    })
    void parsesProjectionAndModifiersInSupportedOrders(String source, boolean distinct, int limit) {
        Query query = parse(source);
        assertFind(query, limit, distinct);
        assertEquals("store.name", query.getSelectedPath().toString());
        assertProperty(query.getPredicate(), "name", PropPredicate.Op.EQ, false, LikeMode.EXACT);
        assertTrue(query.getOrders().isEmpty());
    }

    @Test
    void groupsAndPredicatesBeforeOrAndAppliesIgnoreCaseLocally() {
        Query query = parse("findByNameAndPriceBetweenOrStoreNameStartsWithAndStoreNameIgnoreCase");
        assertFind(query, Integer.MAX_VALUE, false);
        assertNull(query.getSelectedPath());
        assertTrue(query.getOrders().isEmpty());
        var groups = assertInstanceOf(OrPredicate.class, query.getPredicate()).getPredicates();
        assertEquals(2, groups.size());
        var left = assertInstanceOf(AndPredicate.class, groups.get(0)).getPredicates();
        var right = assertInstanceOf(AndPredicate.class, groups.get(1)).getPredicates();
        assertEquals(2, left.size());
        assertEquals(2, right.size());
        assertProperty(left.get(0), "name", PropPredicate.Op.EQ, false, LikeMode.EXACT);
        assertProperty(left.get(1), "price", PropPredicate.Op.BETWEEN, false, LikeMode.EXACT);
        assertProperty(right.get(0), "store.name", PropPredicate.Op.LIKE, false, LikeMode.START);
        assertProperty(right.get(1), "store.name", PropPredicate.Op.EQ, true, LikeMode.EXACT);
    }

    @ParameterizedTest
    @CsvSource({ "Top10, 10", "Top, 1" })
    void parsesLimitedFindWithCompoundOrdering(String top, int limit) {
        Query query = parse("find" + top + "ByNameContainsAndStoreNameStartsWithOrderByNameDescStoreNameAsc");
        assertFind(query, limit, false);
        assertNull(query.getSelectedPath());
        var predicates = assertInstanceOf(AndPredicate.class, query.getPredicate()).getPredicates();
        assertEquals(2, predicates.size());
        assertProperty(predicates.get(0), "name", PropPredicate.Op.LIKE, false, LikeMode.ANYWHERE);
        assertProperty(predicates.get(1), "store.name", PropPredicate.Op.LIKE, false, LikeMode.START);
        assertEquals(2, query.getOrders().size());
        assertOrder(query.getOrders().get(0), "name", OrderMode.DESC);
        assertOrder(query.getOrders().get(1), "store.name", OrderMode.ASC);
    }

    @ParameterizedTest
    @CsvSource({ "deleteXByName, delete[X]ByName", "deleteByNameOrderByName, deleteByName[OrderByName]" })
    void reportsInvalidDeleteClauses(String source, String markedSource) {
        var failure = assertThrows(IllegalArgumentException.class, () -> parse(source));
        assertEquals("Illegal method name \"" + markedSource + "\"", failure.getMessage());
    }

    @ParameterizedTest
    @CsvSource({
            "findByAndName, [AndName]", "findByNameAnd, [NameAnd]",
            "findByOrName, [OrName]", "findByNameOr, [NameOr]",
            "findByAuthorsName, [AuthorsName]"
    })
    void reportsUnresolvedProperties(String source, String markedProperty) {
        var failure = assertThrows(IllegalArgumentException.class, () -> parse(source));
        assertEquals("Cannot resolve the property name \"findBy" + markedProperty + "\" by \"" + Book.class.getName() + "\"",
                failure.getMessage());
    }

    @Test
    void selectsDistinctIdsThroughACollectionAssociation() {
        Query query = parse("findDistinctIdByAuthorsFirstName");
        assertFind(query, Integer.MAX_VALUE, true);
        assertEquals("id", query.getSelectedPath().toString());
        assertProperty(query.getPredicate(), "authors.firstName", PropPredicate.Op.EQ, false, LikeMode.EXACT);
        assertTrue(query.getOrders().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({ "findByNameAndromeda, nameAndromeda", "findByChildOrganization, childOrganization" })
    void keepsConnectorWordsInsidePropertyNames(String source, String path) {
        var query = parse(source, ParserEntity.class);
        assertProperty(query.getPredicate(), path, PropPredicate.Op.EQ, false, LikeMode.EXACT);
    }

    @Test
    void recognizesConnectorsBeforeAnUppercasePropertyName() {
        Query and = parse("findByNameAndChildOrganization", ParserEntity.class);
        Query or = parse("findByNameOrChildOrganization", ParserEntity.class);
        assertConnectorProperties(assertInstanceOf(AndPredicate.class, and.getPredicate()).getPredicates());
        assertConnectorProperties(assertInstanceOf(OrPredicate.class, or.getPredicate()).getPredicates());
    }

    private static void assertConnectorProperties(List<Predicate> predicates) {
        assertEquals(2, predicates.size());
        assertProperty(predicates.get(0), "name", PropPredicate.Op.EQ, false, LikeMode.EXACT);
        assertProperty(predicates.get(1), "childOrganization", PropPredicate.Op.EQ, false, LikeMode.EXACT);
    }

    private static Query parse(String source) {
        return parse(source, Book.class);
    }

    private static Query parse(String source, Class<?> entity) {
        return Query.of(new Context(), new Source(source), ImmutableType.get(entity));
    }

    private static void assertFind(Query query, int limit, boolean distinct) {
        assertEquals(Query.Action.FIND, query.getAction());
        assertEquals(limit, query.getLimit());
        assertEquals(distinct, query.isDistinct());
    }

    private static void assertProperty(Predicate predicate, String path, PropPredicate.Op op, boolean insensitive,
            LikeMode likeMode) {
        var property = assertInstanceOf(PropPredicate.class, predicate);
        assertEquals(path, property.getPath().toString());
        assertEquals(op, property.getOp());
        assertEquals(insensitive, property.isInsensitive());
        assertEquals(likeMode, property.getLikeMode());
    }

    private static void assertOrder(Query.Order order, String path, OrderMode direction) {
        assertEquals(path, order.getPath().toString());
        assertEquals(direction, order.getOrderMode());
    }
}
