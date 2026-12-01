package io.quarkiverse.jimmer.deployment.repository.bytecode;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import org.babyfish.jimmer.Specification;
import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.fetcher.Fetcher;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkiverse.jimmer.runtime.repository.common.Sort;
import io.quarkiverse.jimmer.runtime.repository.parser.AndPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.OrPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.Predicate;
import io.quarkiverse.jimmer.runtime.repository.parser.PropPredicate;
import io.quarkiverse.jimmer.runtime.repository.parser.QueryMethod;
import io.quarkiverse.jimmer.runtime.repository.parser.QueryPlan;
import io.quarkiverse.jimmer.runtime.repository.support.Pagination;
import io.quarkiverse.jimmer.runtime.repository.support.QueryExecutors;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.ParamVar;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.creator.ClassCreator;
import io.quarkus.gizmo2.desc.FieldDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import kotlin.jvm.JvmClassMappingKt;
import kotlin.reflect.KClass;

abstract class MethodCodeWriter {

    private static final MethodDesc EXECUTE = MethodDesc.of(QueryExecutors.class, "execute", Object.class,
            JSqlClientImplementor.class, ImmutableType.class, QueryPlan.class, Pagination.class, Sort.class,
            Specification.class, Fetcher.class, Class.class, Object[].class);

    protected final ClassCodeWriter parent;
    private final Method method;
    private final String id;
    private final Method defaultImplMethod;

    protected MethodCodeWriter(ClassCodeWriter parent, Method method, String id, Method defaultImplMethod) {
        this.parent = parent;
        this.method = method;
        this.id = id;
        this.defaultImplMethod = defaultImplMethod;
    }

    final void write(ClassCreator type) {
        QueryMethod queryMethod;
        if (defaultImplMethod == null) {
            queryMethod = QueryMethod.of(parent.ctx, ImmutableType.get(parent.metadata.getDomainType()), method);
            QueryPlanCodeWriter.write(type, queryPlanFactoryName(), queryMethod.getPlan());
        } else {
            queryMethod = null;
        }
        type.method(MethodDesc.of(method), generated -> {
            generated.public_();
            List<ParamVar> parameters = new ArrayList<>();
            for (Parameter parameter : method.getParameters()) {
                parameters.add(generated.parameter(parameter.getName()));
            }
            generated.body(body -> {
                Expr result;
                if (defaultImplMethod != null) {
                    List<Expr> arguments = new ArrayList<>();
                    arguments.add(generated.this_());
                    arguments.addAll(parameters);
                    result = body.invokeStatic(MethodDesc.of(defaultImplMethod), arguments);
                } else {
                    result = executeQuery(body, generated.this_(), parameters, queryMethod);
                }
                if (method.getReturnType() == void.class) {
                    body.return_();
                } else {
                    body.return_(result);
                }
            });
        });
    }

    protected abstract Expr sqlClient(BlockCreator body, Expr receiver);

    private Expr executeQuery(BlockCreator body, Expr receiver, List<ParamVar> parameters, QueryMethod queryMethod) {
        List<Expr> arguments = new ArrayList<>();
        collectArguments(queryMethod.getQuery().getPredicate(), parameters, arguments);
        return body.invokeStatic(EXECUTE, sqlClient(body, receiver), Expr.staticField(parent.domainTypeField),
                Expr.staticField(FieldDesc.of(parent.implType, queryPlanFieldName(), QueryPlan.class)),
                optionalParameter(parameters, queryMethod.getPageableParamIndex(), Pagination.class),
                optionalParameter(parameters, queryMethod.getSortParamIndex(), Sort.class),
                optionalParameter(parameters, queryMethod.getSpecificationParamIndex(), Specification.class),
                optionalParameter(parameters, queryMethod.getFetcherParamIndex(), Fetcher.class),
                viewType(body, parameters, queryMethod), body.newArray(Object.class, arguments));
    }

    private static Expr optionalParameter(List<ParamVar> parameters, int index, Class<?> type) {
        return index == -1 ? Const.ofNull(type) : parameters.get(index);
    }

    private Expr viewType(BlockCreator body, List<ParamVar> parameters, QueryMethod queryMethod) {
        int index = queryMethod.getViewTypeParamIndex();
        if (index == -1) {
            return queryMethod.getViewType() == null ? Const.ofNull(Class.class) : Const.of(queryMethod.getViewType());
        }
        Expr view = parameters.get(index);
        if (method.getParameterTypes()[index] == KClass.class) {
            return body.invokeStatic(MethodDesc.of(JvmClassMappingKt.class, "getJavaClass", Class.class, KClass.class), view);
        }
        return view;
    }

    // QueryMethodParser assigns logical indexes in this traversal order, skipping implicit method parameters.
    private static void collectArguments(Predicate predicate, List<ParamVar> parameters, List<Expr> arguments) {
        if (predicate instanceof PropPredicate prop) {
            if (prop.getLogicParamIndex() != -1) {
                arguments.add(parameters.get(prop.getParamIndex()));
            }
            if (prop.getLogicParamIndex2() != -1) {
                arguments.add(parameters.get(prop.getParamIndex2()));
            }
        } else if (predicate instanceof AndPredicate and) {
            and.getPredicates().forEach(child -> collectArguments(child, parameters, arguments));
        } else if (predicate instanceof OrPredicate or) {
            or.getPredicates().forEach(child -> collectArguments(child, parameters, arguments));
        }
    }

    String queryPlanFieldName() {
        return "QUERY_PLAN_{" + id + '}';
    }

    String queryPlanFactoryName() {
        return "createQueryPlan_{" + id + '}';
    }

    Method getDefaultImplMethod() {
        return defaultImplMethod;
    }
}
