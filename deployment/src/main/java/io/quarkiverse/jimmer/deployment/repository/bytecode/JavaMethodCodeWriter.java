package io.quarkiverse.jimmer.deployment.repository.bytecode;

import java.lang.reflect.Method;

import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.desc.FieldDesc;

class JavaMethodCodeWriter extends MethodCodeWriter {

    protected JavaMethodCodeWriter(ClassCodeWriter parent, Method method, String id) {
        super(parent, method, id, null);
    }

    @Override
    protected Expr sqlClient(BlockCreator body, Expr receiver) {
        return receiver.field(FieldDesc.of(parent.implType, "sqlClient", JSqlClientImplementor.class));
    }
}
