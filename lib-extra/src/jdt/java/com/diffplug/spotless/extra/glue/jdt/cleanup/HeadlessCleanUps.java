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
package com.diffplug.spotless.extra.glue.jdt.cleanup;

import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.ORGANIZE_IMPORTS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.SORT_MEMBERS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.SORT_MEMBERS_ALL;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.TRY_WITH_RESOURCE;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.refactoring.CompilationUnitChange;
import org.eclipse.jdt.internal.corext.fix.TryWithResourceFixCore;
import org.eclipse.jdt.internal.ui.fix.AbstractCleanUp;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.CleanUpRequirements;
import org.eclipse.jdt.ui.cleanup.ICleanUp;
import org.eclipse.jdt.ui.cleanup.ICleanUpFix;
import org.eclipse.text.edits.ReplaceEdit;

import com.diffplug.spotless.extra.glue.jdt.EclipseJdtSortMembers;

/**
 * Thin {@link ICleanUp} adapters for Eclipse cleanup actions whose core engine already ships in
 * {@code org.eclipse.jdt.core.manipulation} or Spotless ({@code TryWithResourceFixCore},
 * headless import organization, and {@code EclipseJdtSortMembers}), without pulling in {@code jdt.ui}.
 */
final class HeadlessCleanUps {

	private HeadlessCleanUps() {}

	static ICleanUp tryWithResource() {
		return new TryWithResourceCleanUp();
	}

	static ICleanUp organizeImports() {
		return new OrganizeImportsCleanUp();
	}

	static ICleanUp sortMembers() {
		return new SortMembersCleanUp();
	}

	private static final class TryWithResourceCleanUp extends AbstractCleanUp {
		@Override
		public CleanUpRequirements getRequirements() {
			return new CleanUpRequirements(isEnabled(TRY_WITH_RESOURCE), false, false, null);
		}

		@Override
		public ICleanUpFix createFix(CleanUpContext context) {
			if (!isEnabled(TRY_WITH_RESOURCE)) {
				return null;
			}
			return TryWithResourceFixCore.createCleanUp(context.getAST());
		}
	}

	private static final class OrganizeImportsCleanUp extends AbstractCleanUp {
		private static final String[] IMPORT_GROUPS = CleanUpConstants.DEFAULT_IMPORT_ORDER.split(";");

		@Override
		public CleanUpRequirements getRequirements() {
			boolean enabled = isEnabled(ORGANIZE_IMPORTS);
			Map<String, String> options = enabled
					? new HashMap<>(Map.of(JavaCore.COMPILER_PB_UNUSED_IMPORT, JavaCore.WARNING))
					: null;
			return new CleanUpRequirements(enabled, false, false, options);
		}

		@Override
		@SuppressWarnings("unchecked")
		public ICleanUpFix createFix(CleanUpContext context) {
			if (!isEnabled(ORGANIZE_IMPORTS)) {
				return null;
			}
			CompilationUnit ast = context.getAST();
			List<ImportDeclaration> imports = ast.imports();
			if (imports.isEmpty()) {
				return null;
			}
			Set<Integer> unusedStarts = unusedImportPositions(ast);
			Set<String> referenced = referencedSimpleNames(ast);
			String pkg = ast.getPackage() == null ? "" : ast.getPackage().getName().getFullyQualifiedName();
			List<ImportEntry> kept = collectKeptImports(imports, unusedStarts, referenced, pkg);
			String replacement = formatImports(kept);

			ICompilationUnit unit = context.getCompilationUnit();
			int start = imports.get(0).getStartPosition();
			ImportDeclaration last = imports.get(imports.size() - 1);
			int end = last.getStartPosition() + last.getLength();
			return monitor -> {
				String source = unit.getSource();
				int replaceEnd = replacement.isEmpty() ? consumeBlankLinesAfter(source, end) : end;
				if (source.substring(start, replaceEnd).equals(replacement)) {
					return null;
				}
				CompilationUnitChange change = new CompilationUnitChange("Organize imports", unit);
				change.setEdit(new ReplaceEdit(start, replaceEnd - start, replacement));
				return change;
			};
		}

		private record ImportEntry(int group, String statement) implements Comparable<ImportEntry> {

		private static final Comparator<ImportEntry> ORDER = Comparator
				.comparingInt(ImportEntry::group)
				.thenComparing(ImportEntry::statement);

		@Override
		public int compareTo(ImportEntry other) {
			return ORDER.compare(this, other);
		}
	}

	private static Set<Integer> unusedImportPositions(CompilationUnit ast) {
		Set<Integer> positions = new HashSet<>();
		for (IProblem problem : ast.getProblems()) {
			if (problem.getID() == IProblem.UnusedImport) {
				positions.add(problem.getSourceStart());
			}
		}
		return positions;
	}

	private static Set<String> referencedSimpleNames(CompilationUnit ast) {
		Set<String> names = new HashSet<>();
		ast.accept(new ASTVisitor(true) {
			@Override
			public boolean visit(PackageDeclaration node) {
				return false;
			}

			@Override
			public boolean visit(ImportDeclaration node) {
				return false;
			}

			@Override
			public void endVisit(SimpleName node) {
				names.add(node.getIdentifier());
			}
		});
		return names;
	}

	private static List<ImportEntry> collectKeptImports(
			List<ImportDeclaration> imports, Set<Integer> unusedStarts, Set<String> referenced, String currentPkg) {
		Set<ImportEntry> sorted = new TreeSet<>();
		for (ImportDeclaration decl : imports) {
			String fqn = decl.getName().getFullyQualifiedName();
			boolean isModule = Modifier.isModule(decl.getModifiers());
			boolean isStatic = decl.isStatic();
			// Note: JDT also reports isOnDemand() == true for Java 25 `import module` declarations.
			boolean isWildcard = decl.isOnDemand();
			if (isUnused(decl, fqn, isWildcard, unusedStarts, referenced)) {
				continue;
			}
			if (!isWildcard && isImplicitImport(fqn, currentPkg)) {
				continue;
			}
			String keyword = isModule ? "import module " : isStatic ? "import static " : "import ";
			String suffix = isWildcard && !isModule ? ".*;" : ";";
			sorted.add(new ImportEntry(groupOf(fqn, isStatic, isModule), keyword + fqn + suffix));
		}
		return new ArrayList<>(sorted);
	}

	private static boolean isUnused(ImportDeclaration decl, String fqn, boolean isWildcard,
			Set<Integer> unusedStarts, Set<String> referenced) {
		if (unusedStarts.contains(decl.getName().getStartPosition())) {
			return true;
		}
		if (isWildcard) {
			return false;
		}
		String simpleName = fqn.substring(fqn.lastIndexOf('.') + 1);
		return !referenced.contains(simpleName);
	}

	private static boolean isImplicitImport(String fqn, String currentPkg) {
		if (!fqn.contains(".")) {
			return false;
		}
		String pkg = fqn.substring(0, fqn.lastIndexOf('.'));
		return "java.lang".equals(pkg) || pkg.equals(currentPkg);
	}

	private static int groupOf(String fqn, boolean isStatic, boolean isModule) {
		if (isStatic) {
			return 0;
		}
		if (isModule) {
			return IMPORT_GROUPS.length + 2;
		}
		for (int i = 0; i < IMPORT_GROUPS.length; i++) {
			if (fqn.startsWith(IMPORT_GROUPS[i] + ".")) {
				return i + 1;
			}
		}
		return IMPORT_GROUPS.length + 1;
	}

	private static String formatImports(List<ImportEntry> entries) {
		StringBuilder out = new StringBuilder();
		int previousGroup = -1;
		for (ImportEntry entry : entries) {
			if (previousGroup != -1) {
				out.append(entry.group == previousGroup ? "\n" : "\n\n");
			}
			out.append(entry.statement);
			previousGroup = entry.group;
		}
		return out.toString();
	}

	private static int consumeBlankLinesAfter(String source, int offset) {
		int pos = offset;
		while (pos < source.length() && source.charAt(pos) == '\n') {
			pos++;
		}
		return pos;
	}
}

private static final class SortMembersCleanUp extends AbstractCleanUp {
	@Override
	public CleanUpRequirements getRequirements() {
		return new CleanUpRequirements(isEnabled(SORT_MEMBERS), false, false, null);
	}

	@Override
	public ICleanUpFix createFix(CleanUpContext context) {
		if (!isEnabled(SORT_MEMBERS)) {
			return null;
		}
		ICompilationUnit unit = context.getCompilationUnit();
		boolean sortAll = isEnabled(SORT_MEMBERS_ALL);
		return monitor -> {
			String source = unit.getSource();
			String sorted = EclipseJdtSortMembers.sortMembers(source, sortAll);
			if (sorted.equals(source)) {
				return null;
			}
			CompilationUnitChange change = new CompilationUnitChange("Sort members", unit);
			change.setEdit(new ReplaceEdit(0, source.length(), sorted));
			return change;
		};
	}
}}
