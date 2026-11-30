package io.quarkiverse.jimmer.test.repository.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.babyfish.jimmer.meta.ImmutableType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkiverse.jimmer.runtime.repository.parser.Context;
import io.quarkiverse.jimmer.runtime.repository.parser.Path;
import io.quarkiverse.jimmer.runtime.repository.parser.Source;
import io.quarkiverse.jimmer.test.repository.model.Book;

class PathParserTest {

    @ParameterizedTest
    @CsvSource({ "Name, name", "StoreName, store.name" })
    void resolvesPaths(String source, String expectedPath) {
        assertEquals(expectedPath, parse(source).toString());
    }

    @ParameterizedTest
    @CsvSource({
            "Name2, [Name2], Book",
            "Nam, [Nam], Book",
            "StoreName2, Store[Name2], BookStore",
            "StoreNam, [StoreNam], Book"
    })
    void reportsTheUnresolvedSegmentAndItsOwningType(String source, String markedSource, String owner) {
        var failure = assertThrows(IllegalArgumentException.class, () -> parse(source));
        assertEquals("Cannot resolve the property name \"" + markedSource + "\" by \""
                + Book.class.getPackageName() + "." + owner + "\"", failure.getMessage());
    }

    private static Path parse(String source) {
        return Path.of(new Context(), false, new Source(source), ImmutableType.get(Book.class));
    }
}
