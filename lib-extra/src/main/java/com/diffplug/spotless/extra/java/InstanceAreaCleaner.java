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
package com.diffplug.spotless.extra.java;

import java.io.IOException;
import java.lang.ref.Cleaner;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Tracks Solstice OSGi temp dirs from the host classloader so isolated P2 classloaders can be GC'd
 * (preventing Gradle daemon Metaspace leaks) while still deleting temp dirs on GC or JVM exit.
 */
final class InstanceAreaCleaner {

	private static final Cleaner CLEANER = Cleaner.create();
	private static final Set<Path> ACTIVE_AREAS = new HashSet<>();

	static {
		Thread hook = new Thread(InstanceAreaCleaner::deleteAllActive, "spotless-jdt-cleanup-instance-areas");
		hook.setContextClassLoader(null);
		Runtime.getRuntime().addShutdownHook(hook);
	}

	private InstanceAreaCleaner() {}

	static void register(Object owner, Path instanceArea) {
		synchronized (ACTIVE_AREAS) {
			ACTIVE_AREAS.add(instanceArea);
		}
		CLEANER.register(owner, () -> deleteAndUntrack(instanceArea));
	}

	static boolean hasActiveAreas() {
		synchronized (ACTIVE_AREAS) {
			return !ACTIVE_AREAS.isEmpty();
		}
	}

	private static void deleteAndUntrack(Path instanceArea) {
		boolean removed;
		synchronized (ACTIVE_AREAS) {
			removed = ACTIVE_AREAS.remove(instanceArea);
		}
		if (removed) {
			deleteQuietly(instanceArea);
		}
	}

	private static void deleteAllActive() {
		List<Path> snapshot;
		synchronized (ACTIVE_AREAS) {
			snapshot = List.copyOf(ACTIVE_AREAS);
			ACTIVE_AREAS.clear();
		}
		snapshot.forEach(InstanceAreaCleaner::deleteQuietly);
	}

	private static void deleteQuietly(Path root) {
		if (root == null || !Files.exists(root)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(root)) {
			paths.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException ignored) {
					// Best-effort: continue deleting sibling entries if one handle is locked.
				}
			});
		} catch (IOException ignored) {
			// Best-effort cleanup.
		}
	}
}
