package ru.chernyshev.recognizer.utils;

import com.google.common.collect.ImmutableMap;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertNull;

public class EnvUtilsTest {

    @Test
    @Disabled("EnvUtils uses reflection to modify environment variables which is not allowed in Java 21 without --add-opens JVM arguments")
    public void setEnvTest() throws Exception {
        String variable = "some.variable";
        String value = "some.value";

        assertNull(System.getenv().get(variable));
        EnvUtils.setEnv(ImmutableMap.of(variable, value));
        assertThat(System.getenv().get(variable), is(value));
    }
}
