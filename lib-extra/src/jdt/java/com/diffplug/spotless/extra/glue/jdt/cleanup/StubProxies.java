/*
 * Copyright 2024-2026 DiffPlug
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
package com.diffplug.spotless.extra.glue.jdt.cleanup;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.Path;

/** Dynamic-proxy stand-ins for Eclipse {@link IFile} and {@link IProject} outside a workspace. */
final class StubProxies {

	private static final Map<Class<?>, Object> PRIMITIVE_DEFAULTS = Map.of(
			boolean.class, Boolean.FALSE,
			int.class, 0,
			short.class, (short) 0,
			byte.class, (byte) 0,
			long.class, 0L,
			double.class, 0.0d,
			float.class, 0.0f,
			char.class, '\0');

	private StubProxies() {}

	static Object defaultReturnValue(Class<?> returnType) {
		return PRIMITIVE_DEFAULTS.get(returnType);
	}

	private static InvocationHandler buildHandler(Map<String, Object> overrides, String label, boolean selfIsProject) {
		return (proxy, method, args) -> {
			String name = method.getName();
			if (selfIsProject && "getProject".equals(name)) {
				return proxy;
			}
			Object override = overrides.get(name);
			if (override != null) {
				return override;
			}
			return switch (name) {
			case "hashCode" -> System.identityHashCode(proxy);
			case "equals" -> proxy == args[0];
			case "toString" -> label;
			default -> defaultReturnValue(method.getReturnType());
			};
		};
	}

	static IFile createFakeFile() {
		return createFakeFile(CleanUpConstants.DEFAULT_UNIT_NAME, null);
	}

	static IFile createFakeFile(String unitName, IProject project) {
		Map<String, Object> overrides = new HashMap<>();
		overrides.put("getFileExtension", "java");
		overrides.put("getName", unitName);
		overrides.put("getFullPath", new Path("/" + CleanUpConstants.STUB_PROJECT_NAME + "/" + unitName));
		overrides.put("getType", IResource.FILE);
		overrides.put("exists", Boolean.TRUE);
		overrides.put("getModificationStamp", 0L);
		overrides.put("getLocalTimeStamp", 0L);
		overrides.put("getProject", project);
		return (IFile) Proxy.newProxyInstance(
				IFile.class.getClassLoader(),
				new Class<?>[]{IFile.class},
				buildHandler(overrides, "StubIFile[" + unitName + "]", false));
	}

	static IProject createStubProject() {
		Map<String, Object> overrides = Map.of(
				"getName", CleanUpConstants.STUB_PROJECT_NAME,
				"getFullPath", new Path("/" + CleanUpConstants.STUB_PROJECT_NAME),
				"getType", IResource.PROJECT,
				"exists", Boolean.TRUE,
				"isAccessible", Boolean.TRUE,
				"isOpen", Boolean.TRUE);
		return (IProject) Proxy.newProxyInstance(
				IProject.class.getClassLoader(),
				new Class<?>[]{IProject.class},
				buildHandler(overrides, "StubIProject[" + CleanUpConstants.STUB_PROJECT_NAME + "]", true));
	}
}
