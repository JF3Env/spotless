/*
 * Copyright 2026 DiffPlug
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.diffplug.spotless.extra;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/** A valid OSGi bundle whose resource exists only in a Bundle-ClassPath nested jar. */
final class BundleClasspathFixture {

	private BundleClasspathFixture() {}

	static File create(Path directory) throws IOException {
		var nested = new ByteArrayOutputStream();
		try (var jar = new JarOutputStream(nested)) {
			jar.putNextEntry(new JarEntry("bundle-classpath-proof.txt"));
			jar.write("nested resource".getBytes(StandardCharsets.UTF_8));
			jar.closeEntry();
		}
		var manifest = new Manifest();
		manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().putValue("Bundle-SymbolicName", "fixture.nested.bundle");
		manifest.getMainAttributes().putValue("Bundle-Version", "1.0.0");
		manifest.getMainAttributes().putValue("Bundle-ClassPath", "., jdimodel.jar");
		Path bundle = directory.resolve("fixture-bundle.jar");
		try (var jar = new JarOutputStream(Files.newOutputStream(bundle), manifest)) {
			jar.putNextEntry(new JarEntry("jdimodel.jar"));
			jar.write(nested.toByteArray());
			jar.closeEntry();
		}
		return bundle.toFile();
	}

	static void assertVisible(ClassLoader loader) throws IOException {
		try (var resource = loader.getResourceAsStream("bundle-classpath-proof.txt")) {
			assertThat(resource).as("Bundle-ClassPath nested jar must be on the formatter classpath").isNotNull();
			assertThat(new String(resource.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("nested resource");
		}
	}
}
