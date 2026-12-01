package io.quarkiverse.jimmer.deployment.repository.bytecode;

import java.util.List;

import org.babyfish.jimmer.meta.ImmutableType;

import io.quarkiverse.jimmer.runtime.repository.parser.AndPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.OrPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Path;
import io.quarkiverse.jimmer.runtime.repository.parser.Predicate;
import io.quarkiverse.jimmer.runtime.repository.parser.PropPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Query;
import io.quarkiverse.jimmer.runtime.repository.parser.QueryPlan;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.ParamVar;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.creator.ClassCreator;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.MethodDesc;

final class QueryPlanCodeWriter {

    private final BlockCreator body;
    private final ParamVar domainType;

    private QueryPlanCodeWriter(BlockCreator body, ParamVar domainType) {
        this.body = body;
        this.domainType = domainType;
    }

    static void write(ClassCreator creator, String methodName, QueryPlan plan) {
        creator.staticMethod(methodName, method -> {
            method.private_();
            method.synthetic();
            method.returning(QueryPlan.class);
            var domainType = method.parameter("domainType", ImmutableType.class);
            method.body(body -> body.return_(new QueryPlanCodeWriter(body, domainType).plan(plan)));
        });
    }

    private Expr plan(QueryPlan plan) {
        return body.new_(QueryPlan.class, query(plan.query()), Const.of(plan.returnShape()), Const.of(plan.methodDescription()),
                body.listOf(plan.parameters(), parameter -> body.new_(QueryPlan.Parameter.class,
                        Const.of(parameter.name()), Const.of(parameter.dynamic()))));
    }

    private Expr query(Query query) {
        return body.new_(ConstructorDesc.of(Query.class, Query.Action.class, int.class, boolean.class, Path.class,
                Predicate.class, List.class),
                Const.of(query.getAction()), Const.of(query.getLimit()), Const.of(query.isDistinct()),
                path(query.getSelectedPath()), predicate(query.getPredicate()),
                body.listOf(query.getOrders(), order -> body.new_(Query.Order.class,
                        path(order.getPath()), Const.of(order.getOrderMode()))));
    }

    private Expr predicate(Predicate predicate) {
        if (predicate == null) {
            return Const.ofNull(Predicate.class);
        }
        if (predicate instanceof AndPredicate and) {
            return body.invokeStatic(MethodDesc.of(AndPredicate.class, "of", Predicate.class, List.class),
                    body.listOf(and.getPredicates(), this::predicate));
        }
        if (predicate instanceof OrPredicate or) {
            return body.invokeStatic(MethodDesc.of(OrPredicate.class, "of", Predicate.class, List.class),
                    body.listOf(or.getPredicates(), this::predicate));
        }
        if (predicate instanceof PropPredicate.Resolved prop) {
            return body.new_(PropPredicate.Resolved.class, path(prop.getPath()), Const.of(prop.getOp()),
                    Const.of(prop.isInsensitive()), Const.of(prop.getLikeMode()), Const.of(prop.getParamIndex()),
                    Const.of(prop.getLogicParamIndex()), Const.of(prop.getParamIndex2()), Const.of(prop.getLogicParamIndex2()));
        }
        throw new IllegalArgumentException("Unsupported query predicate: " + predicate);
    }

    private Expr path(Path path) {
        if (path == null) {
            return Const.ofNull(Path.class);
        }
        return body.invokeStatic(MethodDesc.of(Path.class, "resolved", Path.class, ImmutableType.class, String[].class),
                domainType, body.newArray(String.class, path.getProps(), prop -> Const.of(prop.getName())));
    }
}
