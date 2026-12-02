package io.quarkiverse.jimmer.deployment.cfg;

import java.util.function.Consumer;

import io.quarkiverse.jimmer.runtime.cfg.JimmerConfigValidator;
import io.quarkus.arc.ActiveResult;
import io.quarkus.arc.processor.BeanConfiguratorBase.CheckActiveGeneration;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.desc.MethodDesc;

public final class JimmerDataSourceActivation {

    private JimmerDataSourceActivation() {
    }

    public static Consumer<CheckActiveGeneration> checkActive(String dataSourceName) {
        return generation -> {
            var body = generation.checkActiveMethod();
            body.return_(body.invokeStatic(MethodDesc.of(JimmerConfigValidator.class, "checkActive",
                    ActiveResult.class, String.class), Const.of(dataSourceName)));
        };
    }
}
