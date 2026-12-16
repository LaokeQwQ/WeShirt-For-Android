package com.laoke.weshirt.buildlogic;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GradleWrapperTest {
    @Test
    public void buildLogicUsesMatchingAndroidPluginApi() throws IOException {
        String root = Files.readString(Path.of("../build.gradle.kts"));
        var plugin = Pattern.compile(Pattern.quote("id(\"com.android.application\") version \"") + "([0-9.]+)\"").matcher(root);
        assertTrue("Missing Android plugin version", plugin.find());
        String buildLogic = Files.readString(Path.of("build.gradle.kts"));
        String expected = "com.android.tools.build:gradle-api:" + plugin.group(1);
        assertTrue("buildSrc must use " + expected, buildLogic.contains("\"" + expected + "\""));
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
