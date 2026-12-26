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

import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_DEFAULT;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_GENERATED;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_ENCODING;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_SEPARATOR;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_RUNTIME_VERSION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_SPECIFICATION_VERSION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_PATH_SEPARATOR;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.INSERT_INFERRED_TYPE_ARGUMENTS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.ORGANIZE_IMPORTS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REMOVE_REDUNDANT_TYPE_ARGUMENTS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.SORT_MEMBERS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.SORT_MEMBERS_ALL;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.TRY_WITH_RESOURCE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.core.runtime.CoreException;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.CatchClause;
import org.eclipse.jdt.core.dom.ChildListPropertyDescriptor;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.EnhancedForStatement;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.ForStatement;
import org.eclipse.jdt.core.dom.IAnnotationBinding;
import org.eclipse.jdt.core.dom.IBinding;
import org.eclipse.jdt.core.dom.IMemberValuePairBinding;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Initializer;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.ParameterizedType;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.PostfixExpression;
import org.eclipse.jdt.core.dom.PrefixExpression;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.TypePattern;
import org.eclipse.jdt.core.dom.VariableDeclarationExpression;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.refactoring.CompilationUnitChange;
import org.eclipse.jdt.internal.corext.fix.PotentialProgrammingProblemsFixCore;
import org.eclipse.jdt.internal.corext.fix.TryWithResourceFixCore;
import org.eclipse.jdt.internal.corext.fix.TypeParametersFixCore;
import org.eclipse.jdt.internal.ui.fix.AbstractCleanUp;
import org.eclipse.jdt.internal.ui.fix.ConstantsForSystemPropertiesCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.MapCleanUpOptions;
import org.eclipse.jdt.internal.ui.fix.TypeParametersCleanUpCore;
import org.eclipse.jdt.internal.ui.text.correction.ProblemLocation;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.CleanUpOptions;
import org.eclipse.jdt.ui.cleanup.CleanUpRequirements;
import org.eclipse.jdt.ui.cleanup.ICleanUp;
import org.eclipse.jdt.ui.cleanup.ICleanUpFix;
import org.eclipse.jdt.ui.text.java.IProblemLocation;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.ReplaceEdit;
import org.eclipse.text.edits.TextEdit;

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

	static ICleanUp serialVersionId() {
		return new SerialVersionIdCleanUp();
	}

	static ICleanUp typeParameters() {
		return new TypeParametersCleanUp();
	}

	static ICleanUp variableDeclarationFinal() {
		return new VariableDeclarationFinalCleanUp();
	}

	static ICleanUp systemPropertyConstants() {
		return new SystemPropertyConstantsCleanUp();
	}

	private static final class SystemPropertyConstantsCleanUp extends AbstractCleanUp {
		private static final List<String> SAFE_SUB_KEYS = List.of(
				CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_ENCODING,
				CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_SEPARATOR,
				CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_RUNTIME_VERSION,
				CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_SPECIFICATION_VERSION,
				CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR,
				CONSTANTS_FOR_SYSTEM_PROPERTY_PATH_SEPARATOR);
		private final ConstantsForSystemPropertiesCleanUpCore delegate = new ConstantsForSystemPropertiesCleanUpCore();

		@Override
		public void setOptions(CleanUpOptions options) {
			Map<String, String> filtered = new HashMap<>();
			filtered.put(CONSTANTS_FOR_SYSTEM_PROPERTY,
					options.isEnabled(CONSTANTS_FOR_SYSTEM_PROPERTY) ? CleanUpOptions.TRUE : CleanUpOptions.FALSE);
			filtered.put(CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED, CleanUpOptions.FALSE);
			for (String key : SAFE_SUB_KEYS) {
				filtered.put(key, options.isEnabled(key) ? CleanUpOptions.TRUE : CleanUpOptions.FALSE);
			}
			delegate.setOptions(new MapCleanUpOptions(filtered));
		}

		@Override
		public CleanUpRequirements getRequirements() {
			return delegate.getRequirements();
		}

		@Override
		public ICleanUpFix createFix(CleanUpContext context) throws CoreException {
			return delegate.createFix(context);
		}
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
				for (Object annotation : node.annotations()) {
					((ASTNode) annotation).accept(this);
				}
				if (node.getJavadoc() != null) {
					node.getJavadoc().accept(this);
				}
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
}

private static final class TypeParametersCleanUp extends AbstractCleanUp {
	private final TypeParametersCleanUpCore delegate = new TypeParametersCleanUpCore();

	@Override
	public void setOptions(CleanUpOptions options) {
		super.setOptions(options);
		delegate.setOptions(options);
	}

	@Override
	public CleanUpRequirements getRequirements() {
		return delegate.getRequirements();
	}

	@Override
	public ICleanUpFix createFix(CleanUpContext context) throws CoreException {
		if (!isEnabled(REMOVE_REDUNDANT_TYPE_ARGUMENTS)) {
			return delegate.createFix(context);
		}
		CompilationUnit ast = context.getAST();
		List<IProblemLocation> safe = new ArrayList<>();
		for (IProblem problem : ast.getProblems()) {
			IProblemLocation location = new ProblemLocation(problem);
			if (problem.getID() == IProblem.RedundantSpecificationOfTypeArguments
					&& hasAnnotatedTypeArgument(TypeParametersFixCore.getParameterizedType(ast, location))) {
				continue;
			}
			safe.add(location);
		}
		return TypeParametersFixCore.createCleanUp(
				ast, safe.toArray(new IProblemLocation[0]), isEnabled(INSERT_INFERRED_TYPE_ARGUMENTS), true);
	}

	private static boolean hasAnnotatedTypeArgument(ParameterizedType type) {
		boolean[] found = {false};
		ASTVisitor visitor = new ASTVisitor() {
			@Override
			public void preVisit(ASTNode node) {
				if (node instanceof Annotation) {
					found[0] = true;
				}
			}
		};
		for (Object arg : type.typeArguments()) {
			((ASTNode) arg).accept(visitor);
			if (found[0]) {
				return true;
			}
		}
		return false;
	}
}

private static final class SerialVersionIdCleanUp extends AbstractCleanUp {
	private static final int CLASS_MOD_MASK = java.lang.reflect.Modifier.PUBLIC
			| java.lang.reflect.Modifier.FINAL
			| java.lang.reflect.Modifier.INTERFACE
			| java.lang.reflect.Modifier.ABSTRACT;
	private static final int FIELD_MOD_MASK = java.lang.reflect.Modifier.PUBLIC
			| java.lang.reflect.Modifier.PRIVATE
			| java.lang.reflect.Modifier.PROTECTED
			| java.lang.reflect.Modifier.STATIC
			| java.lang.reflect.Modifier.FINAL
			| java.lang.reflect.Modifier.VOLATILE
			| java.lang.reflect.Modifier.TRANSIENT;
	private static final int METHOD_MOD_MASK = java.lang.reflect.Modifier.PUBLIC
			| java.lang.reflect.Modifier.PRIVATE
			| java.lang.reflect.Modifier.PROTECTED
			| java.lang.reflect.Modifier.STATIC
			| java.lang.reflect.Modifier.FINAL
			| java.lang.reflect.Modifier.SYNCHRONIZED
			| java.lang.reflect.Modifier.NATIVE
			| java.lang.reflect.Modifier.ABSTRACT
			| java.lang.reflect.Modifier.STRICT;

	private boolean isGeneratedMode() {
		return isEnabled(ADD_MISSING_SERIAL_VERSION_ID)
				&& isEnabled(ADD_MISSING_SERIAL_VERSION_ID_GENERATED);
	}

	private boolean isDefaultMode() {
		return isEnabled(ADD_MISSING_SERIAL_VERSION_ID)
				&& isEnabled(ADD_MISSING_SERIAL_VERSION_ID_DEFAULT);
	}

	@Override
	public CleanUpRequirements getRequirements() {
		boolean enabled = isGeneratedMode() || isDefaultMode();
		Map<String, String> options = enabled
				? new HashMap<>(Map.of(JavaCore.COMPILER_PB_MISSING_SERIAL_VERSION, JavaCore.WARNING))
				: null;
		return new CleanUpRequirements(enabled, false, false, options);
	}

	@Override
	public ICleanUpFix createFix(CleanUpContext context) {
		boolean generated = isGeneratedMode();
		if (!generated && !isDefaultMode()) {
			return null;
		}
		CompilationUnit ast = context.getAST();
		List<ASTNode> targets = new ArrayList<>();
		for (IProblem problem : ast.getProblems()) {
			if (problem.getID() == IProblem.MissingSerialVersion) {
				SimpleName name = PotentialProgrammingProblemsFixCore.getSelectedName(ast, new ProblemLocation(problem));
				targets.add(PotentialProgrammingProblemsFixCore.getDeclarationNode(name));
			}
		}
		if (targets.isEmpty()) {
			return null;
		}
		ASTRewrite rewrite = ASTRewrite.create(ast.getAST());
		for (ASTNode target : targets) {
			long id = generated ? computeSerialVersionUid(target) : 1L;
			insertSerialVersionField(rewrite, target, id);
		}
		ICompilationUnit unit = context.getCompilationUnit();
		return monitor -> {
			String source = unit.getSource();
			TextEdit edit = rewrite.rewriteAST(new Document(source), unit.getJavaProject().getOptions(true));
			CompilationUnitChange change = new CompilationUnitChange("Add serial version ID", unit);
			change.setEdit(edit);
			return change;
		};
	}

	@SuppressWarnings("unchecked")
	private static void insertSerialVersionField(ASTRewrite rewrite, ASTNode target, long id) {
		ChildListPropertyDescriptor property = ((AbstractTypeDeclaration) target).getBodyDeclarationsProperty();
		AST ast = target.getAST();
		VariableDeclarationFragment fragment = ast.newVariableDeclarationFragment();
		fragment.setName(ast.newSimpleName("serialVersionUID"));
		fragment.setInitializer(ast.newNumberLiteral(id + "L"));
		FieldDeclaration field = ast.newFieldDeclaration(fragment);
		field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
		field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
		field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
		field.setType(ast.newPrimitiveType(PrimitiveType.LONG));
		rewrite.getListRewrite(target, property).insertFirst(field, null);
	}

	private static long computeSerialVersionUid(ASTNode declarationNode) {
		ITypeBinding binding = PotentialProgrammingProblemsFixCore.getTypeBinding(declarationNode);
		try (ByteArrayOutputStream bout = new ByteArrayOutputStream();
				DataOutputStream dout = new DataOutputStream(bout)) {
			dout.writeUTF(binaryName(binding));
			List<IMethodBinding> constructors = new ArrayList<>();
			List<IMethodBinding> methods = new ArrayList<>();
			for (IMethodBinding method : binding.getDeclaredMethods()) {
				if (!java.lang.reflect.Modifier.isPrivate(method.getModifiers())) {
					if (method.isConstructor()) {
						constructors.add(method);
					} else {
						methods.add(method);
					}
				}
			}
			dout.writeInt(binding.getModifiers() & CLASS_MOD_MASK);

			List<String> interfaces = new ArrayList<>();
			for (ITypeBinding iface : binding.getInterfaces()) {
				interfaces.add(binaryName(iface));
			}
			Collections.sort(interfaces);
			for (String iface : interfaces) {
				dout.writeUTF(iface);
			}

			List<IVariableBinding> fields = new ArrayList<>();
			for (IVariableBinding field : binding.getDeclaredFields()) {
				int mods = field.getModifiers();
				if (!java.lang.reflect.Modifier.isPrivate(mods)
						|| (!java.lang.reflect.Modifier.isStatic(mods) && !java.lang.reflect.Modifier.isTransient(mods))) {
					fields.add(field);
				}
			}
			fields.sort(Comparator.comparing(IVariableBinding::getName));
			for (IVariableBinding field : fields) {
				dout.writeUTF(field.getName());
				dout.writeInt(field.getModifiers() & FIELD_MOD_MASK);
				dout.writeUTF(jvmTypeDescriptor(field.getType()));
			}

			if (hasStaticInitializer(declarationNode)) {
				dout.writeUTF("<clinit>");
				dout.writeInt(java.lang.reflect.Modifier.STATIC);
				dout.writeUTF("()V");
			}

			constructors.sort(Comparator.comparing(m -> jvmMethodDescriptor(m).replace('/', '.')));
			for (IMethodBinding ctor : constructors) {
				dout.writeUTF("<init>");
				dout.writeInt(ctor.getModifiers() & METHOD_MOD_MASK);
				dout.writeUTF(jvmMethodDescriptor(ctor).replace('/', '.'));
			}

			methods.sort(Comparator.comparing(IMethodBinding::getName)
					.thenComparing(m -> jvmMethodDescriptor(m).replace('/', '.')));
			for (IMethodBinding method : methods) {
				dout.writeUTF(method.getName());
				dout.writeInt(method.getModifiers() & METHOD_MOD_MASK);
				dout.writeUTF(jvmMethodDescriptor(method).replace('/', '.'));
			}

			byte[] digest = MessageDigest.getInstance("SHA-1").digest(bout.toByteArray());
			long hash = 0;
			for (int i = 7; i >= 0; i--) {
				hash = (hash << 8) | (digest[i] & 0xFF);
			}
			return hash;
		} catch (IOException | NoSuchAlgorithmException e) {
			throw new IllegalStateException("Failed to compute serialVersionUID", e);
		}
	}

	private static String binaryName(ITypeBinding binding) {
		return binding.getErasure().getBinaryName();
	}

	private static String jvmTypeDescriptor(ITypeBinding type) {
		if (type.isArray()) {
			return "[".repeat(type.getDimensions()) + jvmTypeDescriptor(type.getElementType());
		}
		if (type.isPrimitive()) {
			return switch (type.getName()) {
			case "boolean" -> "Z";
			case "byte" -> "B";
			case "char" -> "C";
			case "short" -> "S";
			case "int" -> "I";
			case "long" -> "J";
			case "float" -> "F";
			case "double" -> "D";
			default -> "V";
			};
		}
		return "L" + binaryName(type).replace('.', '/') + ";";
	}

	private static String jvmMethodDescriptor(IMethodBinding method) {
		StringBuilder sb = new StringBuilder("(");
		for (ITypeBinding param : method.getParameterTypes()) {
			sb.append(jvmTypeDescriptor(param));
		}
		sb.append(')');
		sb.append(jvmTypeDescriptor(method.getReturnType()));
		return sb.toString();
	}

	private static boolean hasStaticInitializer(ASTNode declarationNode) {
		for (Object decl : ((AbstractTypeDeclaration) declarationNode).bodyDeclarations()) {
			if (decl instanceof Initializer init && Modifier.isStatic(init.getModifiers())) {
				return true;
			}
			if (decl instanceof FieldDeclaration fd && Modifier.isStatic(fd.getModifiers())) {
				for (Object fragment : fd.fragments()) {
					VariableDeclarationFragment vdf = (VariableDeclarationFragment) fragment;
					if (vdf.getInitializer() != null
							&& (!Modifier.isFinal(fd.getModifiers())
									|| vdf.getInitializer().resolveConstantExpressionValue() == null)) {
						return true;
					}
				}
			}
		}
		return false;
	}
}

private static final class VariableDeclarationFinalCleanUp extends AbstractCleanUp {
	private static final Set<String> MUTABLE_TYPE_ANNOTATIONS = Set.of(
			"Data", "Setter", "Entity", "MappedSuperclass", "Embeddable");
	private static final Set<String> DECLARATION_TARGETS = Set.of(
			"PARAMETER", "LOCAL_VARIABLE", "FIELD");

	private boolean isActive() {
		return isEnabled(VARIABLE_DECLARATIONS_USE_FINAL)
				&& (isEnabled(VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS)
						|| isEnabled(VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES)
						|| isEnabled(VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS));
	}

	@Override
	public CleanUpRequirements getRequirements() {
		return new CleanUpRequirements(isActive(), false, false, null);
	}

	@Override
	public ICleanUpFix createFix(CleanUpContext context) {
		if (!isActive()) {
			return null;
		}
		boolean finalParams = isEnabled(VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS);
		boolean finalLocals = isEnabled(VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES);
		boolean finalFields = isEnabled(VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS);
		CompilationUnit ast = context.getAST();
		Set<String> typeUseAnnotations = collectImportedTypeUseAnnotations(ast);
		WriteSummary unitWrites = collectWrites(ast);
		ASTRewrite rewrite = ASTRewrite.create(ast.getAST());
		FinalDeclarationVisitor visitor = new FinalDeclarationVisitor(
				finalParams, finalLocals, finalFields, typeUseAnnotations, unitWrites, rewrite);
		ast.accept(visitor);
		if (!visitor.changed) {
			return null;
		}
		ICompilationUnit unit = context.getCompilationUnit();
		return monitor -> {
			String source = unit.getSource();
			TextEdit edit = rewrite.rewriteAST(new Document(source), unit.getJavaProject().getOptions(true));
			CompilationUnitChange change = new CompilationUnitChange("Add final modifiers", unit);
			change.setEdit(edit);
			return change;
		};
	}

	private static final class FinalDeclarationVisitor extends ASTVisitor {
		private final boolean finalParams;
		private final boolean finalLocals;
		private final boolean finalFields;
		private final Set<String> typeUseAnnotations;
		private final WriteSummary unitWrites;
		private final ASTRewrite rewrite;
		private boolean changed;

		private FinalDeclarationVisitor(boolean finalParams, boolean finalLocals, boolean finalFields,
				Set<String> typeUseAnnotations, WriteSummary unitWrites, ASTRewrite rewrite) {
			this.finalParams = finalParams;
			this.finalLocals = finalLocals;
			this.finalFields = finalFields;
			this.typeUseAnnotations = typeUseAnnotations;
			this.unitWrites = unitWrites;
			this.rewrite = rewrite;
		}

		@Override
		public void endVisit(SingleVariableDeclaration node) {
			if (!isEligibleSingleVariable(node.getParent(), finalParams, finalLocals)
					|| isAlreadyFinal(node)
					|| "_".equals(node.getName().getIdentifier())
					|| unitWrites.isLocalWritten(node.getName())) {
				return;
			}
			insertFinal(rewrite, node, SingleVariableDeclaration.MODIFIERS2_PROPERTY,
					node.modifiers(), typeUseAnnotations);
			changed = true;
		}

		@Override
		public void endVisit(VariableDeclarationStatement node) {
			if (!finalLocals || Modifier.isFinal(node.getModifiers())) {
				return;
			}
			for (Object item : node.fragments()) {
				VariableDeclarationFragment fragment = (VariableDeclarationFragment) item;
				if (fragment.getInitializer() == null
						|| "_".equals(fragment.getName().getIdentifier())
						|| unitWrites.isLocalWritten(fragment.getName())) {
					return;
				}
			}
			insertFinal(rewrite, node, VariableDeclarationStatement.MODIFIERS2_PROPERTY,
					node.modifiers(), typeUseAnnotations);
			changed = true;
		}

		@Override
		public void endVisit(VariableDeclarationExpression node) {
			if (!finalLocals || Modifier.isFinal(node.getModifiers())
					|| !(node.getParent() instanceof ForStatement)
					|| node.fragments().size() != 1) {
				return;
			}
			VariableDeclarationFragment fragment = (VariableDeclarationFragment) node.fragments().get(0);
			if (!"_".equals(fragment.getName().getIdentifier())
					&& !unitWrites.isLocalWritten(fragment.getName())) {
				insertFinal(rewrite, node, VariableDeclarationExpression.MODIFIERS2_PROPERTY,
						node.modifiers(), typeUseAnnotations);
				changed = true;
			}
		}

		@Override
		public void endVisit(FieldDeclaration node) {
			if (finalFields && canMakeFieldFinal(node, unitWrites)) {
				insertFinal(rewrite, node, FieldDeclaration.MODIFIERS2_PROPERTY,
						node.modifiers(), typeUseAnnotations);
				changed = true;
			}
		}
	}

	private static boolean isAlreadyFinal(SingleVariableDeclaration node) {
		if (Modifier.isFinal(node.getModifiers())) {
			return true;
		}
		IVariableBinding binding = node.resolveBinding();
		return binding != null && Modifier.isFinal(binding.getModifiers());
	}

	private static boolean isEligibleSingleVariable(ASTNode parent, boolean finalParams, boolean finalLocals) {
		if (finalParams) {
			if (parent instanceof MethodDeclaration md) {
				return md.getBody() != null;
			}
			if (parent instanceof LambdaExpression) {
				return true;
			}
		}
		if (finalLocals) {
			return parent instanceof CatchClause
					|| parent instanceof EnhancedForStatement
					|| parent instanceof TypePattern;
		}
		return false;
	}

	private static boolean canMakeFieldFinal(FieldDeclaration field, WriteSummary unitWrites) {
		int mods = field.getModifiers();
		if (!Modifier.isPrivate(mods)
				|| Modifier.isStatic(mods)
				|| Modifier.isFinal(mods)
				|| Modifier.isVolatile(mods)
				|| Modifier.isTransient(mods)) {
			return false;
		}
		for (Object mod : field.modifiers()) {
			if (mod instanceof Annotation) {
				return false;
			}
		}
		if (hasMutableTypeAnnotation(field.getParent())) {
			return false;
		}
		for (Object item : field.fragments()) {
			VariableDeclarationFragment fragment = (VariableDeclarationFragment) item;
			if (fragment.getInitializer() == null
					|| unitWrites.isFieldWritten(fragment.getName())) {
				return false;
			}
		}
		return true;
	}

	private static boolean hasMutableTypeAnnotation(ASTNode typeNode) {
		if (!(typeNode instanceof AbstractTypeDeclaration atd)) {
			return false;
		}
		for (Object mod : atd.modifiers()) {
			if (mod instanceof Annotation ann) {
				String fqn = ann.getTypeName().getFullyQualifiedName();
				String simple = fqn.substring(fqn.lastIndexOf('.') + 1);
				if (MUTABLE_TYPE_ANNOTATIONS.contains(simple)) {
					return true;
				}
			}
		}
		return false;
	}

	private static WriteSummary collectWrites(ASTNode root) {
		Set<IBinding> bindings = new HashSet<>();
		Set<String> writtenNames = new HashSet<>();
		root.accept(new ASTVisitor() {
			@Override
			public void endVisit(Assignment node) {
				recordWriteTarget(node.getLeftHandSide(), bindings, writtenNames);
			}

			@Override
			public void endVisit(PrefixExpression node) {
				if (node.getOperator() == PrefixExpression.Operator.INCREMENT
						|| node.getOperator() == PrefixExpression.Operator.DECREMENT) {
					recordWriteTarget(node.getOperand(), bindings, writtenNames);
				}
			}

			@Override
			public void endVisit(PostfixExpression node) {
				recordWriteTarget(node.getOperand(), bindings, writtenNames);
			}
		});
		return new WriteSummary(bindings, writtenNames);
	}

	private static void recordWriteTarget(Expression expr, Set<IBinding> bindings, Set<String> writtenNames) {
		Expression target = expr;
		while (target instanceof ParenthesizedExpression pe) {
			target = pe.getExpression();
		}
		if (target instanceof SimpleName name) {
			IBinding binding = name.resolveBinding();
			if (binding instanceof IVariableBinding vb) {
				bindings.add(vb.getVariableDeclaration());
			}
			writtenNames.add(name.getIdentifier());
		} else if (target instanceof FieldAccess fa) {
			writtenNames.add(fa.getName().getIdentifier());
		} else if (target instanceof QualifiedName qn) {
			writtenNames.add(qn.getName().getIdentifier());
		}
	}

	private record WriteSummary(Set<IBinding> bindings, Set<String> writtenNames) {

	boolean isLocalWritten(SimpleName declName) {
		if (declName.resolveBinding() instanceof IVariableBinding vb) {
			return bindings.contains(vb.getVariableDeclaration());
		}
		return writtenNames.contains(declName.getIdentifier());
	}

	boolean isFieldWritten(SimpleName declName) {
		return writtenNames.contains(declName.getIdentifier());
	}

	}

	private static Set<String> collectImportedTypeUseAnnotations(CompilationUnit ast) {
		Set<String> names = new HashSet<>();
		for (Object item : ast.imports()) {
			ImportDeclaration decl = (ImportDeclaration) item;
			String fqn = decl.getName().getFullyQualifiedName();
			if (decl.isOnDemand()) {
				if ("org.jspecify.annotations".equals(fqn)) {
					names.add("Nullable");
					names.add("NonNull");
				}
			} else if (fqn.startsWith("org.jspecify.annotations.")) {
				names.add(fqn.substring(fqn.lastIndexOf('.') + 1));
			}
		}
		return names;
	}

	private static boolean isTypeUseOnlyAnnotation(Annotation annotation, Set<String> importedTypeUse) {
		String fqn = annotation.getTypeName().getFullyQualifiedName();
		if (fqn.startsWith("org.jspecify.annotations.")) {
			return true;
		}
		ITypeBinding type = annotation.resolveTypeBinding();
		if (type != null) {
			for (IAnnotationBinding meta : type.getAnnotations()) {
				if ("java.lang.annotation.Target".equals(meta.getAnnotationType().getQualifiedName())) {
					boolean hasTypeUse = false;
					boolean hasDeclaration = false;
					for (IMemberValuePairBinding pair : meta.getDeclaredMemberValuePairs()) {
						for (Object element : (Object[]) pair.getValue()) {
							String target = ((IVariableBinding) element).getName();
							if ("TYPE_USE".equals(target)) {
								hasTypeUse = true;
							} else if (DECLARATION_TARGETS.contains(target)) {
								hasDeclaration = true;
							}
						}
					}
					return hasTypeUse && !hasDeclaration;
				}
			}
		}
		return importedTypeUse.contains(fqn.substring(fqn.lastIndexOf('.') + 1));
	}

	private static void insertFinal(ASTRewrite rewrite, ASTNode decl, ChildListPropertyDescriptor property,
			List<?> modifiers, Set<String> typeUseAnnotations) {
		int index = 0;
		for (Object mod : modifiers) {
			if (mod instanceof Annotation ann && isTypeUseOnlyAnnotation(ann, typeUseAnnotations)) {
				break;
			}
			index++;
		}
		rewrite.getListRewrite(decl, property)
				.insertAt(decl.getAST().newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD), index, null);
	}
}}
