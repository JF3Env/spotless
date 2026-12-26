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

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;

import org.eclipse.jdt.internal.corext.fix.CleanUpConstants;
import org.eclipse.jdt.internal.ui.fix.AddAllCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ArrayWithCurlyCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ArraysFillCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.AutoboxingCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.BitwiseConditionalExpressionCleanupCore;
import org.eclipse.jdt.internal.ui.fix.BooleanLiteralCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.BooleanValueRatherThanComparisonCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.BreakLoopCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.CodeStyleCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.CollectionCloningCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ComparingOnCriteriaCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ConstantsForSystemPropertiesCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ControlFlowMergeCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ControlStatementsCleanUp;
import org.eclipse.jdt.internal.ui.fix.ConvertLoopCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.DoWhileRatherThanWhileCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.DoubleNegationCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ElseIfCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.EmbeddedIfCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.EvaluateNullableCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ExtractIncrementCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.InlineDeprecatedMethodCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.InvertEqualsCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.LambdaExpressionsCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ModuleImportsCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.MultiCatchCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.NoStringCreationCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.OneIfRatherThanDuplicateBlocksThatFallThroughCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.OverriddenAssignmentCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PatternCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PatternInstanceofToSwitchCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PatternMatchingForInstanceofCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PlainReplacementCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PotentialProgrammingProblemsCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PrimitiveComparisonCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PrimitiveRatherThanWrapperCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.PullOutIfFromIfElseCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.RedundantComparatorCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.RedundantComparisonStatementCleanUp;
import org.eclipse.jdt.internal.ui.fix.RedundantFallingThroughBlockEndCleanUp;
import org.eclipse.jdt.internal.ui.fix.RedundantIfConditionCleanUp;
import org.eclipse.jdt.internal.ui.fix.RedundantModifiersCleanUp;
import org.eclipse.jdt.internal.ui.fix.RedundantSemicolonsCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.RedundantSuperCallCleanUp;
import org.eclipse.jdt.internal.ui.fix.RenameUnusedVariableCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ReplaceDeprecatedFieldCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ReturnExpressionCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.SimplifyBooleanIfElseCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.StandardComparisonCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.StaticInnerClassCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.StringBufferToStringBuilderCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.StringCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.StringConcatToTextBlockCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.SubstringCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.SuppressWarningsCleanUp;
import org.eclipse.jdt.internal.ui.fix.SwitchCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.SwitchExpressionsCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.TypeParametersCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.UnimplementedCodeCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.UnnecessaryArrayCreationCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.UnnecessaryCodeCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.UnusedCodeCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.UnusedSuppressWarningsCleanUp;
import org.eclipse.jdt.internal.ui.fix.UseIteratorToForLoopCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.ValueOfRatherThanInstantiationCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.VarCleanUpCore;
import org.eclipse.jdt.internal.ui.fix.VariableDeclarationCleanUpCore;
import org.eclipse.jdt.ui.cleanup.ICleanUp;

/**
 * Single source of truth for all headless {@link ICleanUp} implementations, their profile keys,
 * master/subordinate relationships, and minimum Java language levels.
 */
public final class CleanUpRegistry {

	record Entry(Supplier<ICleanUp> factory, List<String> options) {}

	private static final List<Entry> ENTRIES = buildEntries();
	private static final Set<String> SUPPORTED_OPTIONS = collectSupportedOptions(ENTRIES);

	// Formatting and IDE wizard keys that Spotless intentionally ignores (formatting is owned by
	// dedicated Spotless steps).
	private static final Set<String> IGNORED_OPTIONS = Set.of(
			CleanUpConstants.FORMAT_SOURCE_CODE,
			CleanUpConstants.FORMAT_SOURCE_CODE_CHANGES_ONLY,
			CleanUpConstants.FORMAT_COMMENT,
			CleanUpConstants.FORMAT_JAVADOC,
			CleanUpConstants.FORMAT_MULTI_LINE_COMMENT,
			CleanUpConstants.FORMAT_SINGLE_LINE_COMMENT,
			CleanUpConstants.FORMAT_CORRECT_INDENTATION,
			CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES,
			CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES_ALL,
			CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES_IGNORE_EMPTY,
			CleanUpConstants.SHOW_CLEAN_UP_WIZARD,
			CleanUpConstants.CLEANUP_ON_SAVE_ADDITIONAL_OPTIONS,
			CleanUpConstants.CLEANUP_ON_SAVE_PROFILE);

	// Real Eclipse-exported profiles leave radio/subordinate options "true" even when their master
	// toggle is "false". Subordinates whose master is explicitly disabled are inactive in Eclipse.
	private static final Map<String, String> SUBORDINATE_TO_MASTER = Map.ofEntries(
			Map.entry(CleanUpConstants.ADD_MISSING_ANNOTATIONS_DEPRECATED, CleanUpConstants.ADD_MISSING_ANNOTATIONS),
			Map.entry(CleanUpConstants.ADD_MISSING_ANNOTATIONS_OVERRIDE, CleanUpConstants.ADD_MISSING_ANNOTATIONS),
			Map.entry(CleanUpConstants.ADD_MISSING_ANNOTATIONS_OVERRIDE_FOR_INTERFACE_METHOD_IMPLEMENTATION, CleanUpConstants.ADD_MISSING_ANNOTATIONS_OVERRIDE),
			Map.entry(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_DEFAULT, CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID),
			Map.entry(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_GENERATED, CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID),
			Map.entry(CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS_ALWAYS, CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS),
			Map.entry(CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS_NEVER, CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS),
			Map.entry(CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS_NO_FOR_RETURN_AND_THROW, CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS),
			Map.entry(CleanUpConstants.EXPRESSIONS_USE_PARENTHESES_ALWAYS, CleanUpConstants.EXPRESSIONS_USE_PARENTHESES),
			Map.entry(CleanUpConstants.EXPRESSIONS_USE_PARENTHESES_NEVER, CleanUpConstants.EXPRESSIONS_USE_PARENTHESES),
			Map.entry(CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES_ALL, CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES),
			Map.entry(CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES_IGNORE_EMPTY, CleanUpConstants.FORMAT_REMOVE_TRAILING_WHITESPACES),
			Map.entry(CleanUpConstants.FORMAT_JAVADOC, CleanUpConstants.FORMAT_COMMENT),
			Map.entry(CleanUpConstants.FORMAT_MULTI_LINE_COMMENT, CleanUpConstants.FORMAT_COMMENT),
			Map.entry(CleanUpConstants.FORMAT_SINGLE_LINE_COMMENT, CleanUpConstants.FORMAT_COMMENT),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS_ALWAYS, CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS_IF_NECESSARY, CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS_ALWAYS, CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS_IF_NECESSARY, CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_FIELD, CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_METHOD, CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_INSTANCE_ACCESS, CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS),
			Map.entry(CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_SUBTYPE_ACCESS, CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS),
			Map.entry(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES, CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL),
			Map.entry(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS, CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL),
			Map.entry(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS, CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL),
			Map.entry(CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_CONSTRUCTORS, CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_MEMBERS),
			Map.entry(CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_FELDS, CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_MEMBERS),
			Map.entry(CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_METHODS, CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_MEMBERS),
			Map.entry(CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_TYPES, CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_MEMBERS),
			Map.entry(CleanUpConstants.USE_LAMBDA, CleanUpConstants.CONVERT_FUNCTIONAL_INTERFACES),
			Map.entry(CleanUpConstants.USE_ANONYMOUS_CLASS_CREATION, CleanUpConstants.CONVERT_FUNCTIONAL_INTERFACES),
			Map.entry(CleanUpConstants.ALSO_SIMPLIFY_LAMBDA, CleanUpConstants.CONVERT_FUNCTIONAL_INTERFACES),
			Map.entry(CleanUpConstants.CONTROL_STATEMENTS_CONVERT_FOR_LOOP_ONLY_IF_LOOP_VAR_USED, CleanUpConstants.CONTROL_STATEMENTS_CONVERT_FOR_LOOP_TO_ENHANCED),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_ENCODING, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_SEPARATOR, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_RUNTIME_VERSION, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_SPECIFICATION_VERSION, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_PATH_SEPARATOR, CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY),
			Map.entry(CleanUpConstants.STRINGBUFFER_TO_STRINGBUILDER_FOR_LOCALS, CleanUpConstants.STRINGBUFFER_TO_STRINGBUILDER),
			Map.entry(CleanUpConstants.STRINGCONCAT_STRINGBUFFER_STRINGBUILDER, CleanUpConstants.STRINGCONCAT_TO_TEXTBLOCK),
			Map.entry(CleanUpConstants.SORT_MEMBERS_ALL, CleanUpConstants.SORT_MEMBERS),
			Map.entry(CleanUpConstants.OVERRIDDEN_ASSIGNMENT_MOVE_DECL, CleanUpConstants.OVERRIDDEN_ASSIGNMENT));

	private static final Map<String, Integer> MINIMUM_JAVA_VERSION = Map.of(
			CleanUpConstants.USE_VAR, 10,
			CleanUpConstants.USE_STRING_IS_BLANK, 11,
			CleanUpConstants.CONTROL_STATEMENTS_CONVERT_TO_SWITCH_EXPRESSIONS, 14,
			CleanUpConstants.STRINGCONCAT_TO_TEXTBLOCK, 15,
			CleanUpConstants.STRINGCONCAT_STRINGBUFFER_STRINGBUILDER, 15,
			CleanUpConstants.USE_PATTERN_MATCHING_FOR_INSTANCEOF, 16,
			CleanUpConstants.USE_SWITCH_FOR_INSTANCEOF_PATTERN, 21,
			CleanUpConstants.USE_MODULE_IMPORTS, 25);

	private CleanUpRegistry() {}

	private static List<Entry> buildEntries() {
		List<Entry> list = new ArrayList<>();
		// Unused code & declarations
		add(list, UnusedCodeCleanUpCore::new,
				CleanUpConstants.REMOVE_UNUSED_CODE_IMPORTS,
				CleanUpConstants.REMOVE_UNUSED_CODE_LOCAL_VARIABLES,
				CleanUpConstants.REMOVE_UNUSED_CODE_METHOD_PARAMETERS,
				CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_CONSTRUCTORS,
				CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_FELDS,
				CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_MEMBERS,
				CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_METHODS,
				CleanUpConstants.REMOVE_UNUSED_CODE_PRIVATE_TYPES);
		add(list, RenameUnusedVariableCleanUpCore::new,
				CleanUpConstants.REMOVE_UNUSED_CODE_LOCAL_VARIABLES);
		add(list, ControlStatementsCleanUp::new,
				CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS,
				CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS_ALWAYS,
				CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS_NEVER,
				CleanUpConstants.CONTROL_STATEMENTS_USE_BLOCKS_NO_FOR_RETURN_AND_THROW);
		add(list, CodeStyleCleanUpCore::new,
				CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS,
				CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS_ALWAYS,
				CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_FIELD_USE_THIS_IF_NECESSARY,
				CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS,
				CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS_ALWAYS,
				CleanUpConstants.MEMBER_ACCESSES_NON_STATIC_METHOD_USE_THIS_IF_NECESSARY,
				CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS,
				CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_FIELD,
				CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_INSTANCE_ACCESS,
				CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_METHOD,
				CleanUpConstants.MEMBER_ACCESSES_STATIC_QUALIFY_WITH_DECLARING_CLASS_SUBTYPE_ACCESS);
		// Java50CleanUpCore moved into org.eclipse.jdt.core.manipulation in Eclipse 4.40.
		addOptional(list, "org.eclipse.jdt.internal.ui.fix.Java50CleanUpCore",
				CleanUpConstants.ADD_MISSING_ANNOTATIONS,
				CleanUpConstants.ADD_MISSING_ANNOTATIONS_DEPRECATED,
				CleanUpConstants.ADD_MISSING_ANNOTATIONS_OVERRIDE,
				CleanUpConstants.ADD_MISSING_ANNOTATIONS_OVERRIDE_FOR_INTERFACE_METHOD_IMPLEMENTATION,
				CleanUpConstants.VARIABLE_DECLARATION_USE_TYPE_ARGUMENTS_FOR_RAW_TYPE_REFERENCES);
		add(list, UnimplementedCodeCleanUpCore::new,
				CleanUpConstants.ADD_MISSING_METHODES,
				UnimplementedCodeCleanUpCore.MAKE_TYPE_ABSTRACT);
		add(list, SuppressWarningsCleanUp::new, CleanUpConstants.ADD_NECESSARY_SUPPRESS_WARNINGS);
		add(list, UnusedSuppressWarningsCleanUp::new, CleanUpConstants.REMOVE_UNNECESSARY_SUPPRESS_WARNINGS);
		add(list, ModernizationCleanUps::singleUsedField, CleanUpConstants.SINGLE_USED_FIELD);
		add(list, VariableDeclarationCleanUpCore::new,
				CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL,
				CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES,
				CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS,
				CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS);
		add(list, StaticInnerClassCleanUpCore::new, CleanUpConstants.STATIC_INNER_CLASS);
		add(list, PotentialProgrammingProblemsCleanUpCore::new,
				CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID,
				CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_DEFAULT,
				CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_GENERATED);
		add(list, StringCleanUpCore::new,
				CleanUpConstants.ADD_MISSING_NLS_TAGS,
				CleanUpConstants.REMOVE_UNNECESSARY_NLS_TAGS);

		// Lambdas, pattern matching, switch & control flow
		add(list, LambdaExpressionsCleanUpCore::new,
				CleanUpConstants.CONVERT_FUNCTIONAL_INTERFACES,
				CleanUpConstants.USE_LAMBDA,
				CleanUpConstants.USE_ANONYMOUS_CLASS_CREATION,
				CleanUpConstants.ALSO_SIMPLIFY_LAMBDA,
				CleanUpConstants.SIMPLIFY_LAMBDA_EXPRESSION_AND_METHOD_REF);
		add(list, ComparingOnCriteriaCleanUpCore::new, CleanUpConstants.COMPARING_ON_CRITERIA);
		add(list, ModernizationCleanUps::instanceofKeyword, CleanUpConstants.INSTANCEOF);
		add(list, PatternMatchingForInstanceofCleanUpCore::new, CleanUpConstants.USE_PATTERN_MATCHING_FOR_INSTANCEOF);
		add(list, SwitchCleanUpCore::new, CleanUpConstants.USE_SWITCH);
		add(list, PatternInstanceofToSwitchCleanUpCore::new, CleanUpConstants.USE_SWITCH_FOR_INSTANCEOF_PATTERN);
		add(list, SwitchExpressionsCleanUpCore::new, CleanUpConstants.CONTROL_STATEMENTS_CONVERT_TO_SWITCH_EXPRESSIONS);
		add(list, ConvertLoopCleanUpCore::new,
				CleanUpConstants.CONTROL_STATEMENTS_CONVERT_FOR_LOOP_TO_ENHANCED,
				CleanUpConstants.CONTROL_STATEMENTS_CONVERT_FOR_LOOP_ONLY_IF_LOOP_VAR_USED);
		add(list, UseIteratorToForLoopCleanUpCore::new,
				CleanUpConstants.CONTROL_STATEMENTS_CONVERT_FOR_LOOP_TO_ENHANCED,
				CleanUpConstants.CONTROL_STATEMENTS_CONVERT_FOR_LOOP_ONLY_IF_LOOP_VAR_USED);
		add(list, HeadlessCleanUps::tryWithResource, CleanUpConstants.TRY_WITH_RESOURCE);
		add(list, MultiCatchCleanUpCore::new, CleanUpConstants.MULTI_CATCH);
		add(list, BreakLoopCleanUpCore::new, CleanUpConstants.BREAK_LOOP);
		add(list, ControlFlowCleanUps::unloopedWhile, CleanUpConstants.UNLOOPED_WHILE);
		add(list, ControlFlowCleanUps::unreachableBlock, CleanUpConstants.UNREACHABLE_BLOCK);
		add(list, ControlFlowCleanUps::uselessContinue, CleanUpConstants.REMOVE_USELESS_CONTINUE);
		add(list, ControlFlowCleanUps::uselessReturn, CleanUpConstants.REMOVE_USELESS_RETURN);
		add(list, ControlFlowCleanUps::reduceIndentation, CleanUpConstants.REDUCE_INDENTATION);
		add(list, ControlFlowCleanUps::mergeConditionalBlocks, CleanUpConstants.MERGE_CONDITIONAL_BLOCKS);
		add(list, ControlFlowCleanUps::pullUpAssignment, CleanUpConstants.PULL_UP_ASSIGNMENT);
		add(list, ControlFlowMergeCleanUpCore::new, CleanUpConstants.CONTROLFLOW_MERGE);
		add(list, DoWhileRatherThanWhileCleanUpCore::new, CleanUpConstants.DO_WHILE_RATHER_THAN_WHILE);
		add(list, ElseIfCleanUpCore::new, CleanUpConstants.ELSE_IF);
		add(list, EmbeddedIfCleanUpCore::new, CleanUpConstants.RAISE_EMBEDDED_IF);
		add(list, OneIfRatherThanDuplicateBlocksThatFallThroughCleanUpCore::new,
				CleanUpConstants.ONE_IF_RATHER_THAN_DUPLICATE_BLOCKS_THAT_FALL_THROUGH);
		add(list, PullOutIfFromIfElseCleanUpCore::new, CleanUpConstants.PULL_OUT_IF_FROM_IF_ELSE);
		add(list, RedundantFallingThroughBlockEndCleanUp::new, CleanUpConstants.REDUNDANT_FALLING_THROUGH_BLOCK_END);
		add(list, RedundantIfConditionCleanUp::new, CleanUpConstants.REDUNDANT_IF_CONDITION);
		add(list, SimplifyBooleanIfElseCleanUpCore::new, CleanUpConstants.SIMPLIFY_BOOLEAN_IF_ELSE);
		add(list, ReturnExpressionCleanUpCore::new, CleanUpConstants.RETURN_EXPRESSION);
		add(list, OverriddenAssignmentCleanUpCore::new,
				CleanUpConstants.OVERRIDDEN_ASSIGNMENT,
				CleanUpConstants.OVERRIDDEN_ASSIGNMENT_MOVE_DECL);
		add(list, ExtractIncrementCleanUpCore::new, CleanUpConstants.EXTRACT_INCREMENT);

		// Primitives, booleans, expressions, comparisons & strings
		add(list, ExpressionCleanUps::numberSuffix, CleanUpConstants.NUMBER_SUFFIX);
		add(list, AutoboxingCleanUpCore::new, CleanUpConstants.USE_AUTOBOXING);
		add(list, ModernizationCleanUps::primitiveParsing, CleanUpConstants.PRIMITIVE_PARSING);
		add(list, ModernizationCleanUps::primitiveSerialization, CleanUpConstants.PRIMITIVE_SERIALIZATION);
		add(list, ModernizationCleanUps::useUnboxing, CleanUpConstants.USE_UNBOXING);
		add(list, PrimitiveComparisonCleanUpCore::new, CleanUpConstants.PRIMITIVE_COMPARISON);
		add(list, PrimitiveRatherThanWrapperCleanUpCore::new, CleanUpConstants.PRIMITIVE_RATHER_THAN_WRAPPER);
		add(list, ValueOfRatherThanInstantiationCleanUpCore::new, CleanUpConstants.VALUEOF_RATHER_THAN_INSTANTIATION);
		add(list, BooleanLiteralCleanUpCore::new, CleanUpConstants.PREFER_BOOLEAN_LITERAL);
		add(list, BooleanValueRatherThanComparisonCleanUpCore::new, CleanUpConstants.BOOLEAN_VALUE_RATHER_THAN_COMPARISON);
		add(list, DoubleNegationCleanUpCore::new, CleanUpConstants.DOUBLE_NEGATION);
		add(list, ExpressionCleanUps::pushDownNegation, CleanUpConstants.PUSH_DOWN_NEGATION);
		add(list, ExpressionCleanUps::lazyLogicalOperator, CleanUpConstants.USE_LAZY_LOGICAL_OPERATOR);
		add(list, ExpressionCleanUps::strictlyEqualOrDifferent, CleanUpConstants.STRICTLY_EQUAL_OR_DIFFERENT);
		add(list, ExpressionCleanUps::ternaryOperator, CleanUpConstants.TERNARY_OPERATOR);
		add(list, ExpressionCleanUps::operandFactorization, CleanUpConstants.OPERAND_FACTORIZATION);
		add(list, ExpressionCleanUps::alwaysParentheses,
				CleanUpConstants.EXPRESSIONS_USE_PARENTHESES,
				CleanUpConstants.EXPRESSIONS_USE_PARENTHESES_ALWAYS);
		add(list, ExpressionCleanUps::neverParentheses,
				CleanUpConstants.EXPRESSIONS_USE_PARENTHESES,
				CleanUpConstants.EXPRESSIONS_USE_PARENTHESES_NEVER);
		add(list, BitwiseConditionalExpressionCleanupCore::new, CleanUpConstants.CHECK_SIGN_OF_BITWISE_OPERATION);
		add(list, EvaluateNullableCleanUpCore::new, CleanUpConstants.EVALUATE_NULLABLE);
		add(list, StandardComparisonCleanUpCore::new, CleanUpConstants.STANDARD_COMPARISON);
		add(list, InvertEqualsCleanUpCore::new, CleanUpConstants.INVERT_EQUALS);
		add(list, ModernizationCleanUps::objectsEquals, CleanUpConstants.USE_OBJECTS_EQUALS);
		add(list, ModernizationCleanUps::objectsHash, CleanUpConstants.MODERNIZE_HASH);
		add(list, RedundantComparatorCleanUpCore::new, CleanUpConstants.REDUNDANT_COMPARATOR);
		add(list, RedundantComparisonStatementCleanUp::new, CleanUpConstants.REMOVE_REDUNDANT_COMPARISON_STATEMENT);
		add(list, NoStringCreationCleanUpCore::new, CleanUpConstants.NO_STRING_CREATION);
		add(list, PlainReplacementCleanUpCore::new, CleanUpConstants.PLAIN_REPLACEMENT);
		add(list, SubstringCleanUpCore::new, CleanUpConstants.SUBSTRING);
		add(list, ModernizationCleanUps::useStringIsBlank, CleanUpConstants.USE_STRING_IS_BLANK);
		add(list, ModernizationCleanUps::stringJoin, CleanUpConstants.JOIN);
		add(list, PatternCleanUpCore::new, CleanUpConstants.PRECOMPILE_REGEX);
		add(list, ConstantsForSystemPropertiesCleanUpCore::new,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_ENCODING,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_FILE_SEPARATOR,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_RUNTIME_VERSION,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_JAVA_SPECIFICATION_VERSION,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR,
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_PATH_SEPARATOR);
		add(list, StringBufferToStringBuilderCleanUpCore::new,
				CleanUpConstants.STRINGBUFFER_TO_STRINGBUILDER,
				CleanUpConstants.STRINGBUFFER_TO_STRINGBUILDER_FOR_LOCALS);
		add(list, ModernizationCleanUps::stringBuilder, CleanUpConstants.STRINGBUILDER);

		// Arrays, collections, maps, deprecations & redundancies
		add(list, ArraysFillCleanUpCore::new, CleanUpConstants.ARRAYS_FILL);
		add(list, ArrayWithCurlyCleanUpCore::new, CleanUpConstants.ARRAY_WITH_CURLY);
		// Run bulk-operation simplification before collection copy-constructor cleanup.
		add(list, AddAllCleanUpCore::new, CleanUpConstants.CONTROL_STATEMENTS_USE_ADD_ALL);
		add(list, CollectionCloningCleanUpCore::new, CleanUpConstants.COLLECTION_CLONING);
		add(list, ModernizationCleanUps::useDirectlyMapMethod, CleanUpConstants.USE_DIRECTLY_MAP_METHOD);
		add(list, ModernizationCleanUps::mapCloning, CleanUpConstants.MAP_CLONING);
		add(list, InlineDeprecatedMethodCleanUpCore::new, CleanUpConstants.REPLACE_DEPRECATED_CALLS);
		add(list, ReplaceDeprecatedFieldCleanUpCore::new, CleanUpConstants.REPLACE_DEPRECATED_FIELDS);
		add(list, TypeParametersCleanUpCore::new,
				CleanUpConstants.INSERT_INFERRED_TYPE_ARGUMENTS,
				CleanUpConstants.REMOVE_REDUNDANT_TYPE_ARGUMENTS);
		add(list, UnnecessaryCodeCleanUpCore::new,
				CleanUpConstants.REMOVE_UNNECESSARY_CASTS,
				CleanUpConstants.REMOVE_UNUSED_CODE_METHOD_PARAMETERS);
		add(list, UnnecessaryArrayCreationCleanUpCore::new, CleanUpConstants.REMOVE_UNNECESSARY_ARRAY_CREATION);
		add(list, RedundantModifiersCleanUp::new, CleanUpConstants.REMOVE_REDUNDANT_MODIFIERS);
		add(list, RedundantSemicolonsCleanUpCore::new, CleanUpConstants.REMOVE_REDUNDANT_SEMICOLONS);
		add(list, RedundantSuperCallCleanUp::new, CleanUpConstants.REDUNDANT_SUPER_CALL);

		// Late-stage modernizations, import organization, and member sorting
		add(list, StringConcatToTextBlockCleanUpCore::new,
				CleanUpConstants.STRINGCONCAT_TO_TEXTBLOCK,
				CleanUpConstants.STRINGCONCAT_STRINGBUFFER_STRINGBUILDER);
		add(list, VarCleanUpCore::new, CleanUpConstants.USE_VAR);
		add(list, ModuleImportsCleanUpCore::new, CleanUpConstants.USE_MODULE_IMPORTS);
		add(list, HeadlessCleanUps::organizeImports, CleanUpConstants.ORGANIZE_IMPORTS);
		add(list, HeadlessCleanUps::sortMembers,
				CleanUpConstants.SORT_MEMBERS,
				CleanUpConstants.SORT_MEMBERS_ALL);
		return List.copyOf(list);
	}

	private static void add(List<Entry> list, Supplier<ICleanUp> factory, String... options) {
		list.add(new Entry(factory, List.of(options)));
	}

	static void addOptional(List<Entry> list, String className, String... options) {
		try {
			Class<?> cls = Class.forName(className);
			Constructor<?> ctor = cls.getDeclaredConstructor();
			list.add(new Entry(() -> instantiate(ctor), List.of(options)));
		} catch (ReflectiveOperationException ignored) {
			// Absent in older JDT versions (e.g. Java50CleanUpCore was moved to core.manipulation in 4.40).
		}
	}

	private static ICleanUp instantiate(Constructor<?> ctor) {
		try {
			return (ICleanUp) ctor.newInstance();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Failed to instantiate " + ctor.getDeclaringClass().getName(), e);
		}
	}

	private static Set<String> collectSupportedOptions(List<Entry> entries) {
		Set<String> supported = new HashSet<>();
		for (Entry entry : entries) {
			supported.addAll(entry.options);
		}
		return Set.copyOf(supported);
	}

	/**
	 * Returns {@code true} when {@code key} is an active {@code cleanup.* = true} action in
	 * {@code settings}, excluding ignored formatting/UI keys and subordinate options whose
	 * controlling master toggle is explicitly disabled.
	 */
	public static boolean isEffectivelyEnabled(Properties settings, String key) {
		if (!key.startsWith("cleanup.") || !"true".equals(settings.getProperty(key)) || IGNORED_OPTIONS.contains(key)) {
			return false;
		}
		String master = SUBORDINATE_TO_MASTER.get(key);
		while (master != null) {
			String masterValue = settings.getProperty(master);
			if (masterValue != null && !"true".equals(masterValue)) {
				return false;
			}
			master = SUBORDINATE_TO_MASTER.get(master);
		}
		return true;
	}

	/** Sorted diagnostics for enabled options this pipeline cannot honor. */
	public static List<String> profileProblems(Properties settings, String javaVersion) {
		int major = parseMajorJavaVersion(javaVersion);
		return settings.stringPropertyNames().stream()
				.filter(key -> isEffectivelyEnabled(settings, key))
				.sorted()
				.map(key -> {
					if (!SUPPORTED_OPTIONS.contains(key)) {
						return key + ": not implemented by the headless cleanup registry";
					}
					int minimum = MINIMUM_JAVA_VERSION.getOrDefault(key, 8);
					return major < minimum ? key + ": requires Java " + minimum + " or later (configured " + javaVersion + ")" : "";
				})
				.filter(problem -> !problem.isEmpty())
				.toList();
	}

	private static int parseMajorJavaVersion(String javaVersion) {
		String normalized = javaVersion.startsWith("1.") ? javaVersion.substring(2) : javaVersion;
		return Integer.parseInt(normalized);
	}

	/** Builds a fresh list of every registered cleanup instance, in application order. */
	public static List<ICleanUp> buildAll() {
		return ENTRIES.stream().map(entry -> entry.factory.get()).toList();
	}

	/** Builds only the cleanup instances that have at least one active option in {@code settings}. */
	public static List<ICleanUp> buildFor(Properties settings) {
		List<ICleanUp> active = new ArrayList<>();
		for (Entry entry : ENTRIES) {
			if (entry.options.stream().anyMatch(key -> isEffectivelyEnabled(settings, key))) {
				active.add(entry.factory.get());
			}
		}
		return List.copyOf(active);
	}

	/** Returns the set of all {@code cleanup.*} option keys supported by the active JDT runtime. */
	public static Set<String> supportedOptions() {
		return SUPPORTED_OPTIONS;
	}
}
