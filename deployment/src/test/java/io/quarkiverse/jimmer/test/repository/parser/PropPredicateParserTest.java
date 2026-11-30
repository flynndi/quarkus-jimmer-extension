package io.quarkiverse.jimmer.test.repository.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.ast.LikeMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkiverse.jimmer.runtime.repository.parser.Context;
import io.quarkiverse.jimmer.runtime.repository.parser.PropPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Source;
import io.quarkiverse.jimmer.test.repository.model.Book;

class PropPredicateParserTest {

    @ParameterizedTest
    @CsvSource({
            "NameIs, name, EQ, EXACT",
            "NameNot, name, NE, EXACT",
            "PriceLessThan, price, LT, EXACT",
            "PriceLessThanEqual, price, LE, EXACT",
            "PriceGreaterThan, price, GT, EXACT",
            "PriceGreaterThanEqual, price, GE, EXACT",
            "PriceBetween, price, BETWEEN, EXACT",
            "PriceNotBetween, price, NOT_BETWEEN, EXACT",
            "StoreIsNull, store, NULL, EXACT",
            "StoreIsNotNull, store, NOT_NULL, EXACT",
            "StoreIdIn, storeId, IN, EXACT",
            "StoreIdNotIn, storeId, NOT_IN, EXACT",
            "NameLike, name, LIKE, ANYWHERE",
            "NameNotLike, name, NOT_LIKE, ANYWHERE",
            "NameContains, name, LIKE, ANYWHERE",
            "NameStartsWith, name, LIKE, START",
            "NameEndsWith, name, LIKE, END"
    })
    void parsesPropertyAndOperator(String source, String path, PropPredicate.Op operator, LikeMode likeMode) {
        PropPredicate predicate = PropPredicate.of(new Context(), false, false,
                new Source(source), ImmutableType.get(Book.class));

        assertEquals(path, predicate.getPath().toString());
        assertEquals(operator, predicate.getOp());
        assertEquals(likeMode, predicate.getLikeMode());
        assertFalse(predicate.isInsensitive());
    }

    @Test
    void rejectsIgnoreCaseWhenAllIgnoreCaseIsAlreadySet() {
        var failure = assertThrows(IllegalArgumentException.class, () -> PropPredicate.of(new Context(), false, true,
                new Source("AIgnoreCase"), ImmutableType.get(Book.class)));
        assertEquals("The predicate \"[AIgnoreCase]\" cannot be ignore case when \"AllIgnoreCase\" is already set",
                failure.getMessage());
    }
}
