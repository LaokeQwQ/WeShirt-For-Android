package com.laoke.weshirt.buildlogic;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GradleWrapperTest {
    @Test
    public void buildLogicProvidesTheOnlyAndroidPluginVersion() throws IOException {
        String buildLogic = Files.readString(Path.of("build.gradle.kts"));
        assertTrue(buildLogic.contains("implementation(\"com.android.tools.build:gradle:"));
        assertFalse(buildLogic.contains("com.android.tools.build:gradle-api:"));
        for (String path : new String[] {"../build.gradle.kts", "../app/build.gradle.kts"}) {
            String script = Files.readString(Path.of(path));
            assertFalse("AGP already comes from buildSrc", script.contains("id(\"com.android.application\") version"));
        }
    }

    @Test
    public void wrapperPinsAnOfficialReleaseAndChecksItsDistribution() throws IOException {
        Properties wrapper = new Properties();
        try (var input = Files.newInputStream(Path.of("../gradle/wrapper/gradle-wrapper.properties"))) {
            wrapper.load(input);
        }
        assertTrue(wrapper.getProperty("distributionUrl", "").matches(
                "https://services\\.gradle\\.org/distributions/gradle-\\d+(?:\\.\\d+){1,2}-bin\\.zip"));
        assertTrue(wrapper.getProperty("distributionSha256Sum", "").matches("[0-9a-f]{64}"));
        assertEquals("true", wrapper.getProperty("validateDistributionUrl"));
    }
}
