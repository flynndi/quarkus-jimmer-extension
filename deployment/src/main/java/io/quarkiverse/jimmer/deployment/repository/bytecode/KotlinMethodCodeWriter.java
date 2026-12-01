package io.quarkiverse.jimmer.deployment.repository.bytecode;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import org.babyfish.jimmer.sql.kt.KSqlClient;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkiverse.jimmer.runtime.repository.support.KRepositoryImpl;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.desc.MethodDesc;

class KotlinMethodCodeWriter extends MethodCodeWriter {

    protected KotlinMethodCodeWriter(ClassCodeWriter parent, Method method, String id) {
        super(parent, method, id, findDefaultImpl(parent.metadata.getRepositoryInterface(), method));
    }

    @Override
    protected Expr sqlClient(BlockCreator body, Expr receiver) {
        Expr kotlinClient = body.invokeVirtual(MethodDesc.of(KRepositoryImpl.class, "getSql", KSqlClient.class), receiver);
        return body.invokeInterface(MethodDesc.of(KSqlClient.class, "getJavaClient", JSqlClientImplementor.class),
                kotlinClient);
    }

    private static Method findDefaultImpl(Class<?> repositoryInterface, Method method) {
        for (Class<?> nested : repositoryInterface.getClasses()) {
            if (nested.getSimpleName().equals("DefaultImpls")) {
                Class<?>[] parameterTypes = method.getParameterTypes();
                Class<?>[] withReceiver = new Class<?>[parameterTypes.length + 1];
                withReceiver[0] = repositoryInterface;
                System.arraycopy(parameterTypes, 0, withReceiver, 1, parameterTypes.length);
                try {
                    Method impl = nested.getMethod(method.getName(), withReceiver);
                    return Modifier.isStatic(impl.getModifiers()) ? impl : null;
                } catch (NoSuchMethodException ex) {
                    return null;
                }
            }
        }
        return null;
    }
}
