package io.quarkiverse.jimmer.it.event;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.babyfish.jimmer.sql.event.AssociationEvent;
import org.babyfish.jimmer.sql.event.EntityEvent;
import org.jboss.logging.Logger;

import io.quarkiverse.jimmer.it.entity.Book;
import io.quarkiverse.jimmer.it.entity.BookProps;
import io.quarkiverse.jimmer.it.entity.BookStoreProps;

@ApplicationScoped
public class ChangeEventObserves {

    private static final Logger LOG = Logger.getLogger(ChangeEventObserves.class);

    public void entityChangeEvent(@Observes EntityEvent<?> entityEvent) {
        if (entityEvent.getImmutableType().getJavaClass() == Book.class) {
            LOG.infof("The object `Book` is changed \told: %s, \tnew: %s", entityEvent.getOldEntity(),
                    entityEvent.getNewEntity());
        }
    }

    public void associationChangeEvent(@Observes AssociationEvent associationEvent) {
        if (associationEvent.isChanged(BookProps.STORE)) {
            LOG.infof(
                    "The many-to-one association `Book.store` is changed, \tbook id: %s, \tdetached book store id: %s, \tattached book store id: %s",
                    associationEvent.getSourceId(), associationEvent.getDetachedTargetId(),
                    associationEvent.getAttachedTargetId());
        } else if (associationEvent.isChanged(BookStoreProps.BOOKS)) {
            LOG.infof(
                    "The one-to-many association `BookStore.books` is changed, \tbook store id: %s, \tdetached book id: %s, \tattached book id: %s",
                    associationEvent.getSourceId(), associationEvent.getDetachedTargetId(),
                    associationEvent.getAttachedTargetId());
        }
    }
}
