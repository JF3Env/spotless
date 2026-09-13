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
import java.util.LinkedHashSet;
import java.util.List;

import dev.equo.solstice.NestedJars;
import dev.equo.solstice.p2.CacheLocations;

/** Completes Bundle-ClassPath regardless of how the enclosing bundles were provisioned. */
final class NestedJarClasspath {
	private NestedJarClasspath() {}

	static List<File> complete(Collection<File> classpath) {
		var complete = new LinkedHashSet<>(classpath);
		for (var nested : NestedJars.inFiles(classpath).extractAllNestedJars(CacheLocations.p2nestedJars())) {
			complete.add(nested.getValue());
		}
		return List.copyOf(complete);
	}
}
