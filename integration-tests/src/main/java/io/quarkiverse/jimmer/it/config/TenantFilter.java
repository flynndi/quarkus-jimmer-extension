package io.quarkiverse.jimmer.it.config;

import jakarta.enterprise.context.ApplicationScoped;

import org.babyfish.jimmer.sql.filter.Filter;
import org.babyfish.jimmer.sql.filter.FilterArgs;
import org.jboss.logging.Logger;

import io.quarkiverse.jimmer.it.entity.TenantAwareProps;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class TenantFilter implements Filter<TenantAwareProps> {

    private static final Logger LOG = Logger.getLogger(TenantFilter.class);

    @Override
    public void filter(FilterArgs<TenantAwareProps> args) {
        LOG.infof("args: %s", args);
        LOG.infof("args.getTable(): %s", args.getTable());
        args.where(args.getTable().tenant().eq("a"));
    }
}
