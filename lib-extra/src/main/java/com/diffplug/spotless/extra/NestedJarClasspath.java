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

import java.io.File;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

import javax.annotation.Nullable;

import dev.equo.solstice.NestedJars;
import dev.equo.solstice.p2.CacheLocations;

/** Completes Bundle-ClassPath regardless of how the enclosing bundles were provisioned. */
final class NestedJarClasspath {
	private NestedJarClasspath() {}

	static List<File> complete(Collection<File> classpath) {
		return complete(classpath, null);
	}

	static List<File> complete(Collection<File> classpath, @Nullable File cacheDirectory) {
		// Serialize extraction with P2Provisioner because Solstice's nested-jar cache is shared on disk.
		synchronized (P2Provisioner.class) {
			File nestedJarsDir = cacheDirectory != null
					? new File(cacheDirectory, NestedJars.DIR)
					: CacheLocations.p2nestedJars();
			var complete = new LinkedHashSet<>(classpath);
			var seenNames = new HashSet<String>();
			for (File jar : classpath) {
				seenNames.add(jar.getName());
			}
			for (var nested : NestedJars.inFiles(classpath).extractAllNestedJars(nestedJarsDir)) {
				File extracted = nested.getValue();
				if (seenNames.add(extracted.getName())) {
					complete.add(extracted);
				}
			}
			return List.copyOf(complete);
		}
	}
}
