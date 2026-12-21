/*******************************************************************************
 * Copyright (c) 2023 Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Jobst - initial API and implementation and/or initial documentation
 *   Franz Höpfinger - fix false unused-import warnings for values used only
 *                      in System Configuration
 *******************************************************************************/
package org.eclipse.fordiac.ide.structuredtextalgorithm.ui.builder;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Path;
import org.eclipse.core.runtime.Status;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.data.AnyType;
import org.eclipse.fordiac.ide.model.data.ArrayType;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.DirectlyDerivedType;
import org.eclipse.fordiac.ide.model.data.ErrorDataType;
import org.eclipse.fordiac.ide.model.datatype.helper.InternalAttributeDeclarations;
import org.eclipse.fordiac.ide.model.datatype.helper.TypeDeclarationParser;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.eval.variable.VariableOperations;
import org.eclipse.fordiac.ide.model.helpers.ImportHelper;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.libraryElement.Attribute;
import org.eclipse.fordiac.ide.model.libraryElement.BaseFBType;
import org.eclipse.fordiac.ide.model.libraryElement.ECTransition;
import org.eclipse.fordiac.ide.model.libraryElement.FBNetwork;
import org.eclipse.fordiac.ide.model.libraryElement.FBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.Import;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.TypedSubApp;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.value.TypedValueConverter;
import org.eclipse.fordiac.ide.structuredtextalgorithm.resource.STAlgorithmResource;
import org.eclipse.fordiac.ide.structuredtextcore.resource.LibraryElementXtextResource;
import org.eclipse.fordiac.ide.structuredtextcore.stcore.STSource;
import org.eclipse.fordiac.ide.structuredtextcore.stcore.util.STCoreUtil;
import org.eclipse.fordiac.ide.structuredtextcore.ui.validation.ModelIssueListValidationMesageAcceptor;
import org.eclipse.fordiac.ide.structuredtextcore.ui.validation.ValidationUtil;
import org.eclipse.fordiac.ide.structuredtextcore.validation.STCoreImportValidator;
import org.eclipse.fordiac.ide.structuredtextcore.validation.STCoreTypeUsageCollector;
import org.eclipse.fordiac.ide.structuredtextcore.validation.STCoreVariableUsageValidator;
import org.eclipse.fordiac.ide.structuredtextcore.validation.STCoreVariableUsageValidator.VariableState;
import org.eclipse.xtext.builder.IXtextBuilderParticipant;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.editor.validation.MarkerCreator;
import org.eclipse.xtext.util.CancelIndicator;
import org.eclipse.xtext.validation.CheckMode;
import org.eclipse.xtext.validation.IResourceValidator;
import org.eclipse.xtext.validation.Issue;
import org.eclipse.xtext.validation.IssueSeveritiesProvider;

import com.google.inject.Inject;
import com.google.inject.Provider;

public class STAlgorithmInitialValueBuilderParticipant implements IXtextBuilderParticipant {

	@Inject
	private MarkerCreator markerCreator;

	@Inject
	private Provider<STCoreTypeUsageCollector> typeUsageCollectorProvider;

	@Inject
	private STCoreImportValidator importValidator;

	@Inject
	private IssueSeveritiesProvider severitiesProvider;

	@Override
	public void build(final IBuildContext context, final IProgressMonitor monitor) throws CoreException {
		final List<IResourceDescription.Delta> deltas = getRelevantDeltas(context);
		for (final var delta : deltas) {
			if (monitor.isCanceled()) {
				throw new OperationCanceledException();
			}
			if (delta.getOld() != null) {
				doClean(delta);
			}
			if (delta.getNew() != null) {
				doBuild(delta, context, monitor);
			}
		}
	}

	protected void doBuild(final IResourceDescription.Delta delta, final IBuildContext context,
			final IProgressMonitor monitor) throws CoreException {
		try {
			final IFile file = getFile(delta.getNew().getURI());
			final STCoreTypeUsageCollector typeUsageCollector = typeUsageCollectorProvider.get();
			final boolean ignoreWarnings = ValidationUtil.isIgnoreWarnings(file);
			final Resource resource = context.getResourceSet().getResource(delta.getUri(), true);
			final ModelIssueListValidationMesageAcceptor acceptor = new ModelIssueListValidationMesageAcceptor();
			final STCoreVariableUsageValidator variableUsageValidator = new STCoreVariableUsageValidator(acceptor,
					severitiesProvider.getIssueSeverities(resource));
			prepare(resource, variableUsageValidator);
			validateContents(resource, delta, typeUsageCollector, variableUsageValidator, ignoreWarnings, context,
					monitor);
			validateImports(resource, delta, typeUsageCollector, ignoreWarnings, monitor);
			validateUnused(variableUsageValidator, acceptor, delta, ignoreWarnings, monitor);
		} catch (final OperationCanceledException e) {
			throw e;
		} catch (final RuntimeException e) {
			throw new CoreException(Status.error("Exception processing build delta " + delta.getUri().toString(), e)); //$NON-NLS-1$
		}
	}

	@SuppressWarnings("static-method")
	protected void doClean(final IResourceDescription.Delta delta) throws CoreException {
		final IFile file = getFile(delta.getOld().getURI());
		if (file != null && file.exists()) {
			file.deleteMarkers(FordiacErrorMarker.INITIAL_VALUE_MARKER, true, IResource.DEPTH_INFINITE);
			file.deleteMarkers(FordiacErrorMarker.TYPE_DECLARATION_MARKER, true, IResource.DEPTH_INFINITE);
			file.deleteMarkers(FordiacErrorMarker.CONDITION_EXPRESSION_MARKER, true, IResource.DEPTH_INFINITE);
			file.deleteMarkers(FordiacErrorMarker.IMPORT_MARKER, true, IResource.DEPTH_INFINITE);
			file.deleteMarkers(FordiacErrorMarker.UNUSED_MARKER, true, IResource.DEPTH_INFINITE);
		}
	}

	protected static void prepare(final Resource resource, final STCoreVariableUsageValidator variableUsageValidator) {
		for (final EObject object : resource.getContents()) {
			if (object instanceof final BaseFBType baseFBType) {
				variableUsageValidator.addVariables(baseFBType);
				variableUsageValidator.addVariables(baseFBType.getInternalVars());
				variableUsageValidator.addVariables(baseFBType.getInternalConstVars(),
						EnumSet.of(VariableState.UNUSED, VariableState.UNREAD));
				variableUsageValidator.addVariables(baseFBType.getInternalFbs(), EnumSet.of(VariableState.UNUSED));
			}
		}
	}

	protected void validateContents(final Resource resource, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector,
			final STCoreVariableUsageValidator variableUsageValidator, final boolean ignoreWarnings,
			final IBuildContext context, final IProgressMonitor monitor) throws CoreException {
		final TreeIterator<EObject> allContents = EcoreUtil.getAllContents(resource, true);
		while (allContents.hasNext()) {
			if (monitor.isCanceled()) {
				throw new OperationCanceledException();
			}
			switch (allContents.next()) {
			case final FBNetworkElement fbNetworkElement when fbNetworkElement.isMapped()
					&& fbNetworkElement.getMapping().getTo() == fbNetworkElement ->
				allContents.prune();
			case final FBNetwork network when network.eContainer() instanceof TypedSubApp -> allContents.prune();
			case final Attribute attribute -> {
				validateType(attribute, delta, typeUsageCollector, ignoreWarnings, context, monitor);
				validateValue(attribute, delta, typeUsageCollector, variableUsageValidator, ignoreWarnings, context,
						monitor);
			}
			case final VarDeclaration varDeclaration -> {
				validateType(varDeclaration, delta, typeUsageCollector, variableUsageValidator, ignoreWarnings, context,
						monitor);
				validateValue(varDeclaration, delta, typeUsageCollector, variableUsageValidator, ignoreWarnings,
						context, monitor);
			}
			case final ECTransition transition -> validateConditionExpression(transition, delta, typeUsageCollector,
					variableUsageValidator, ignoreWarnings, context, monitor);
			case final STSource source -> {
				typeUsageCollector.collectUsedTypes(source);
				variableUsageValidator.addReferences(source);
				allContents.prune();
			}
			default -> {
				// ignore
			}
			}
		}
	}

	protected void validateType(final VarDeclaration varDeclaration, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector,
			final STCoreVariableUsageValidator variableUsageValidator, final boolean ignoreWarnings,
			final IBuildContext context, final IProgressMonitor monitor) throws CoreException {
		if (ValidationUtil.isContainedInTypedInstance(varDeclaration)) {
			// do not validate type declarations inside typed instances, since those are
			// declared in the context of the type
			return;
		}
		final List<Issue> issues = new ArrayList<>();
		if (varDeclaration.getType() instanceof AnyType) {
			if (varDeclaration.isArray()
					&& !TypeDeclarationParser.isValidSimpleTypeDeclaration(varDeclaration.getArraySizeString())) {
				validate(varDeclaration.getArraySize(), delta, typeUsageCollector, variableUsageValidator, issues,
						context);
				issues.replaceAll(issue -> ValidationUtil.convertToModelIssue(issue, varDeclaration.getArraySize()));
			} else {
				typeUsageCollector.addUsedType(varDeclaration.getType());
			}
		}
		if (monitor.isCanceled()) {
			throw new OperationCanceledException();
		}
		if (!issues.isEmpty()) {
			final IFile file = getFile(delta.getUri());
			if (file != null && file.exists()) {
				createMarkers(file, FordiacErrorMarker.TYPE_DECLARATION_MARKER, issues, ignoreWarnings, monitor);
			}
		}
	}

	protected void validateValue(final VarDeclaration varDeclaration, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector,
			final STCoreVariableUsageValidator variableUsageValidator, final boolean ignoreWarnings,
			final IBuildContext context, final IProgressMonitor monitor) throws CoreException {
		final String value = getValue(varDeclaration);
		// do not parse value if blank or variable has invalid type
		if (value.isBlank() || !(varDeclaration.getType() instanceof AnyType)) {
			return;
		}
		// only track usage if the type is an error type; it is already reported
		// elsewhere, so parsing the value against it would only add a misleading marker
		if (isErrorType(varDeclaration.getType())) {
			validate(varDeclaration.getValue(), delta, typeUsageCollector, variableUsageValidator, new ArrayList<>(),
					context);
			return;
		}

		final List<Issue> issues = new ArrayList<>();
		final LibraryElement featureType = STCoreUtil.getFeatureType(varDeclaration);
		try {
			new TypedValueConverter((DataType) featureType, true).validate(value);
		} catch (final Exception _) {
			validate(varDeclaration.getValue(), delta, typeUsageCollector, variableUsageValidator, issues, context);
			issues.replaceAll(issue -> ValidationUtil.convertToModelIssue(issue, varDeclaration.getValue()));
		}
		if (monitor.isCanceled()) {
			throw new OperationCanceledException();
		}
		if (!issues.isEmpty()) {
			final IFile file = getFile(delta.getUri());
			if (file != null && file.exists()) {
				createMarkers(file, FordiacErrorMarker.INITIAL_VALUE_MARKER, issues, ignoreWarnings, monitor);
			}
		}
	}

	@SuppressWarnings("unused")
	protected static void validateType(final Attribute attribute, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector, final boolean ignoreWarnings,
			final IBuildContext context, final IProgressMonitor monitor) {
		if (attribute.getAttributeDeclaration() != null) {
			typeUsageCollector.addUsedType(attribute.getAttributeDeclaration());
		} else if (attribute.getType() instanceof AnyType) {
			typeUsageCollector.addUsedType(attribute.getType());
		}
	}

	protected void validateValue(final Attribute attribute, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector,
			final STCoreVariableUsageValidator variableUsageValidator, final boolean ignoreWarnings,
			final IBuildContext context, final IProgressMonitor monitor) throws CoreException {
		final String value = getValue(attribute);
		if (value.isBlank() || !(attribute.getType() instanceof AnyType)
				|| InternalAttributeDeclarations.isInternalAttribute(attribute.getAttributeDeclaration())) {
			return;
		}
		final DataType featureType = getActualType(attribute);
		// only track usage if the type is an error type; it is already reported
		// elsewhere, so parsing the value against it would only add a misleading marker
		if (isErrorType(featureType)) {
			validate(attribute, delta, typeUsageCollector, variableUsageValidator, new ArrayList<>(), context);
			return;
		}

		final List<Issue> issues = new ArrayList<>();
		try {
			new TypedValueConverter(featureType, attribute.getAttributeDeclaration() != null).validate(value);
		} catch (final Exception _) {
			validate(attribute, delta, typeUsageCollector, variableUsageValidator, issues, context);
			issues.replaceAll(issue -> ValidationUtil.convertToModelIssue(issue, attribute,
					LibraryElementPackage.Literals.ATTRIBUTE__VALUE));
		}
		if (monitor.isCanceled()) {
			throw new OperationCanceledException();
		}
		if (!issues.isEmpty()) {
			final IFile file = getFile(delta.getUri());
			if (file != null && file.exists()) {
				createMarkers(file, FordiacErrorMarker.INITIAL_VALUE_MARKER, issues, ignoreWarnings, monitor);
			}
		}
	}

	protected void validateConditionExpression(final ECTransition transition, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector,
			final STCoreVariableUsageValidator variableUsageValidator, final boolean ignoreWarnings,
			final IBuildContext context, final IProgressMonitor monitor) throws CoreException {
		final List<Issue> issues = new ArrayList<>();
		if (VariableOperations.hasConditionExpression(transition)) {
			validate(transition, delta, typeUsageCollector, variableUsageValidator, issues, context);
			issues.replaceAll(issue -> ValidationUtil.convertToModelIssue(issue, transition,
					LibraryElementPackage.Literals.EC_TRANSITION__CONDITION_EXPRESSION));
		}
		if (monitor.isCanceled()) {
			throw new OperationCanceledException();
		}
		if (!issues.isEmpty()) {
			final IFile file = getFile(delta.getUri());
			if (file != null && file.exists()) {
				createMarkers(file, FordiacErrorMarker.CONDITION_EXPRESSION_MARKER, issues, ignoreWarnings, monitor);
			}
		}
	}

	protected void validateImports(final Resource resource, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector, final boolean ignoreWarnings,
			final IProgressMonitor monitor) throws CoreException {
		for (final EObject object : resource.getContents()) {
			if (object instanceof final LibraryElement libraryElement) {
				validateImports(libraryElement, delta, typeUsageCollector.getUsedTypes(), ignoreWarnings, monitor);
			}
		}
	}

	protected void validateImports(final LibraryElement element, final IResourceDescription.Delta delta,
			final Set<QualifiedName> usedTypes, final boolean ignoreWarnings, final IProgressMonitor monitor)
			throws CoreException {
		final List<Import> imports = ImportHelper.getImports(element);
		if (imports.isEmpty()) {
			return;
		}

		final String packageName = PackageNameHelper.getPackageName(element);
		final ModelIssueListValidationMesageAcceptor acceptor = new ModelIssueListValidationMesageAcceptor();
		importValidator.validateImports(packageName, imports, usedTypes, acceptor);
		if (!acceptor.isEmpty()) {
			final IFile file = getFile(delta.getUri());
			if (file != null && file.exists()) {
				createMarkers(file, FordiacErrorMarker.IMPORT_MARKER, acceptor.getIssues(), ignoreWarnings, monitor);
			}
		}
	}

	protected void validateUnused(final STCoreVariableUsageValidator variableUsageValidator,
			final ModelIssueListValidationMesageAcceptor acceptor, final IResourceDescription.Delta delta,
			final boolean ignoreWarnings, final IProgressMonitor monitor) throws CoreException {
		variableUsageValidator.validateUnused();
		if (!acceptor.isEmpty()) {
			final IFile file = getFile(delta.getUri());
			if (file != null && file.exists()) {
				createMarkers(file, FordiacErrorMarker.UNUSED_MARKER, acceptor.getIssues(), ignoreWarnings, monitor);
			}
		}
	}

	protected static void validate(final EObject element, final IResourceDescription.Delta delta,
			final STCoreTypeUsageCollector typeUsageCollector,
			final STCoreVariableUsageValidator variableUsageValidator, final List<Issue> issues,
			final IBuildContext context) {
		final String fragment = LibraryElementXtextResource
				.toExternalFragment(element.eResource().getURIFragment(element));
		final URI uri = delta.getUri().appendQuery(fragment);
		Resource resource = context.getResourceSet().getResource(uri, false);
		if (resource == null) {
			// STCoreToBeBuiltComputerContribution should add all relevant sub-element URIs,
			// so the Xtext builder should already load them for us
			ILog.get().warn("Missing resource in builder participant for " + uri); //$NON-NLS-1$
			resource = context.getResourceSet().getResource(uri, true);
		}
		if (resource instanceof final XtextResource xtextResource) {
			EcoreUtil.resolveAll(xtextResource);
			final IResourceValidator validator = xtextResource.getResourceServiceProvider().getResourceValidator();
			issues.addAll(validator.validate(xtextResource, CheckMode.FAST_ONLY, CancelIndicator.NullImpl));
		}
		if (!resource.getContents().isEmpty()) {
			typeUsageCollector.collectUsedTypes(resource.getContents().getFirst());
			variableUsageValidator.addReferences(resource.getContents().getFirst());
		}
	}

	protected void createMarkers(final IFile file, final String type, final List<Issue> issues,
			final boolean ignoreWarnings, final IProgressMonitor monitor) throws CoreException {
		for (final Issue issue : issues) {
			if (monitor.isCanceled()) {
				throw new OperationCanceledException();
			}
			if (ValidationUtil.shouldProcess(issue, ignoreWarnings)) {
				markerCreator.createMarker(issue, file, type);
			}
		}
	}

	protected static String getValue(final VarDeclaration varDeclaration) {
		if (varDeclaration.getValue() != null && varDeclaration.getValue().getValue() != null) {
			return varDeclaration.getValue().getValue();
		}
		return ""; //$NON-NLS-1$
	}

	protected static String getValue(final Attribute attribute) {
		if (attribute.getValue() != null) {
			return attribute.getValue();
		}
		return ""; //$NON-NLS-1$
	}

	protected static DataType getActualType(final Attribute attribute) {
		if (attribute.getType() instanceof final DirectlyDerivedType directlyDerivedType) {
			return directlyDerivedType.getBaseType();
		}
		return attribute.getType();
	}

	protected static boolean isErrorType(final DataType type) {
		if (type instanceof final DirectlyDerivedType directlyDerivedType) {
			return isErrorType(directlyDerivedType.getBaseType());
		}
		if (type instanceof final ArrayType arrayType) {
			return isErrorType(arrayType.getBaseType());
		}
		return type instanceof ErrorDataType;
	}

	protected List<IResourceDescription.Delta> getRelevantDeltas(final IBuildContext context) {
		return context.getDeltas().stream().filter(this::isRelevantDelta).toList();
	}

	protected boolean isRelevantDelta(final IResourceDescription.Delta delta) {
		return STAlgorithmResource.isValidUri(delta.getUri()) && !delta.getUri().hasQuery();
	}

	protected static IFile getFile(final URI uri) {
		if (uri.isPlatformResource()) {
			return ResourcesPlugin.getWorkspace().getRoot().getFile(new Path(uri.toPlatformString(true)));
		}
		return null;
	}
}
