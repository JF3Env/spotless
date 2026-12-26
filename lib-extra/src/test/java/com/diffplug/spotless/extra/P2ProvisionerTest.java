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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.diffplug.spotless.Provisioner;

import dev.equo.solstice.p2.P2ClientCache;
import dev.equo.solstice.p2.P2Model;
import dev.equo.solstice.p2.P2QueryCache;
import dev.equo.solstice.p2.P2QueryResult;

class P2ProvisionerTest {
	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void nestedJarsAreIncludedRegardlessOfTheirRepository(boolean fromMavenCentral, @TempDir Path directory) throws Exception {
		var bundle = BundleClasspathFixture.create(directory);
		P2Model model = mock();
		P2QueryResult query = mock();
		Provisioner maven = mock();
		when(model.query(P2ClientCache.PREFER_OFFLINE, P2QueryCache.ALLOW)).thenReturn(query);
		when(query.getJarsOnMavenCentral()).thenReturn(fromMavenCentral ? List.of("fixture:bundle:1") : List.of());
		when(query.getJarsNotOnMavenCentral()).thenReturn(fromMavenCentral ? List.of() : List.of(bundle));
		when(maven.provisionWithTransitives(eq(false), anyCollection())).thenReturn(fromMavenCentral ? Set.of(bundle) : Set.of());
		var cacheDir = directory.resolve("p2-cache").toFile();
		var otherCacheDir = directory.resolve("other-p2-cache").toFile();
		var classpath = P2Provisioner.createDefault().provisionP2Dependencies(P2ModelWrapper.wrap(model), maven, cacheDir);
		assertThat(classpath).contains(bundle).doesNotHaveDuplicates();
		assertThat(NestedJarClasspath.complete(classpath, cacheDir)).containsExactlyElementsOf(classpath);
		assertThat(NestedJarClasspath.complete(classpath, otherCacheDir)).containsExactlyElementsOf(classpath);
		var urls = new ArrayList<URL>();
		for (var jar : classpath) {
			urls.add(jar.toURI().toURL());
		}
		try (var loader = new URLClassLoader(urls.toArray(URL[]::new), null)) {
			BundleClasspathFixture.assertVisible(loader);
		}
	}
}
