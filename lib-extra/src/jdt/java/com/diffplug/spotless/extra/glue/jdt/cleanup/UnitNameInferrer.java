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

import java.io.File;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks a unit name (e.g. {@code "Foo.java"}) for the AST parser to use.
 *
 * <p>Prefers the real {@code .java} filename when supplied (handling {@code package-info.java},
 * {@code module-info.java}, annotations, and multiple top-level declarations accurately). When
 * no filename is available, infers the name from the first top-level {@code public} type
 * declaration so the compiler does not emit
 * {@code "The public type X must be defined in its own file"}, which would otherwise suppress
 * problem-based cleanups such as {@code remove_unused_imports}.
 */
final class UnitNameInferrer {

	private static final Pattern COMMENTS = Pattern.compile("//[^\\r\\n]*|/\\*[\\s\\S]*?\\*/");

	private static final String MODIFIER = "(?:abstract|final|sealed|non-sealed|strictfp)";

	/**
	 * Matches the first {@code public class|interface|@interface|record|enum Name} declaration,
	 * allowing valid modifiers before or after {@code public} and Unicode/{@code $} identifiers.
	 */
	private static final Pattern PUBLIC_TYPE_PATTERN = Pattern.compile(
			"(?m)^[ \\t]*(?:" + MODIFIER + "\\s+)*public\\s+(?:" + MODIFIER + "\\s+)*"
					+ "(?:@interface|class|interface|enum|record)\\s+"
					+ "([\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*)");

	private UnitNameInferrer() {}

	/** Uses the actual {@code .java} filename when present; otherwise infers from {@code source}. */
	static String resolve(String source, File file) {
		if (file != null && file.getName().endsWith(".java")) {
			return file.getName();
		}
		return infer(source);
	}

	/**
	 * @param source non-null source code; pass an empty string for "no source available"
	 * @return the inferred unit name (e.g. {@code "Foo.java"}) or
	 *         {@link CleanUpConstants#DEFAULT_UNIT_NAME} when no public type declaration is found
	 * @throws NullPointerException if {@code source} is null
	 */
	static String infer(String source) {
		Objects.requireNonNull(source, "source");
		String withoutComments = COMMENTS.matcher(source).replaceAll("");
		Matcher m = PUBLIC_TYPE_PATTERN.matcher(withoutComments);
		if (m.find()) {
			return m.group(1) + ".java";
		}
		return CleanUpConstants.DEFAULT_UNIT_NAME;
	}
}
