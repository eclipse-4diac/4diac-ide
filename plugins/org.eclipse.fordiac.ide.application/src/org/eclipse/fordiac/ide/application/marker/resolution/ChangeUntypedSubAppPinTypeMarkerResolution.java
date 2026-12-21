/*******************************************************************************
 * Copyright (c) 2026 Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Jobst - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.application.marker.resolution;

import java.text.MessageFormat;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.application.Messages;
import org.eclipse.fordiac.ide.model.commands.change.ChangeArraySizeCommand;
import org.eclipse.fordiac.ide.model.commands.change.ChangeDataTypeCommand;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.GenericTypes;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.libraryElement.Connection;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.UntypedSubApp;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.util.LibraryElementValidator;
import org.eclipse.fordiac.ide.model.validation.LinkConstraints;
import org.eclipse.gef.commands.Command;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.PlatformUI;

/**
 * A best-effort resolution for untyped subapp pin type mismatches. It may leave
 * mismatches unresolved, introduce other mismatches, or assign an invalid type.
 * Direct repair of generic-to-generic mismatches is outside its scope.
 */
public class ChangeUntypedSubAppPinTypeMarkerResolution extends AbstractCommandMarkerResolution<Connection> {

	private static final String UNTYPED_SUB_APP_CLASS_URI_STRING = EcoreUtil
			.getURI(LibraryElementPackage.Literals.UNTYPED_SUB_APP).toString();
	private static final String INTERFACE_LIST_CLASS_URI_STRING = EcoreUtil
			.getURI(LibraryElementPackage.Literals.INTERFACE_LIST).toString();

	private final Map<LibraryElementInfo, Map<IInterfaceElement, TypeConstraint>> constraints = new HashMap<>();
	private final SortedSet<String> errors = new TreeSet<>();
	private boolean changes;

	public ChangeUntypedSubAppPinTypeMarkerResolution(final IMarker marker) {
		super(marker, Connection.class);
	}

	@Override
	protected boolean prepare(final IMarker[] markers, final IProgressMonitor monitor) {
		final SubMonitor progress = SubMonitor.convert(monitor, markers.length);
		constraints.clear();
		errors.clear();
		changes = false;
		for (final IMarker marker : markers) {
			if (progress.isCanceled()) {
				throw new OperationCanceledException();
			}
			computeConstraints(marker);
			progress.worked(1);
		}

		constraints.forEach(this::checkConstraints);
		return errors.isEmpty() || showErrorDialog(errors, changes);
	}

	private void computeConstraints(final IMarker marker) {
		final IResource resource = marker.getResource();

		final LibraryElementInfo info = getOrCreateInfo(resource);
		if (info == null || info.libraryElement() == null) {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_CannotLoad,
					resource.getFullPath()));
			return;
		}

		final Connection connection = getElement(marker, info.libraryElement());
		if (connection == null) {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_CannotResolveConnection,
					marker.getAttribute(IMarker.LOCATION, Messages.ChangeUntypedSubAppPinTypeMarkerResolution_Unknown),
					PackageNameHelper.getFullTypeName(info.libraryElement())));
			return;
		}
		if (connection.getSource() == null || connection.getDestination() == null) {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_InvalidConnection,
					marker.getAttribute(IMarker.LOCATION, Messages.ChangeUntypedSubAppPinTypeMarkerResolution_Unknown),
					PackageNameHelper.getFullTypeName(info.libraryElement())));
			return;
		}

		computeConstraints(info, connection);
	}

	private void computeConstraints(final LibraryElementInfo info, final Connection connection) {
		final IInterfaceElement source = connection.getSource();
		final IInterfaceElement destination = connection.getDestination();
		final boolean sourceAdaptable = isAdaptable(source);
		final boolean destinationAdaptable = isAdaptable(destination);
		if (sourceAdaptable && destinationAdaptable) {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_BothAdaptable,
					source.getQualifiedName(), destination.getQualifiedName(),
					PackageNameHelper.getFullTypeName(info.libraryElement())));
		} else if (sourceAdaptable) {
			final DataType destinationType = TypeConstraint.getFullType(destination);
			if (destinationType == null) {
				handleInvalidType(info, destination);
			} else {
				traverseLeft(info, source, destination, new HashSet<>());
			}
		} else if (destinationAdaptable) {
			final DataType sourceType = TypeConstraint.getFullType(source);
			if (sourceType == null) {
				handleInvalidType(info, source);
			} else {
				traverseRight(info, destination, source, new HashSet<>());
			}
		} else {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_NeitherAdaptable,
					source.getQualifiedName(), destination.getQualifiedName(),
					PackageNameHelper.getFullTypeName(info.libraryElement())));
		}
	}

	protected boolean traverseLeft(final LibraryElementInfo info, final IInterfaceElement element,
			final IInterfaceElement reference, final Set<IInterfaceElement> active) {
		final DataType constraint = TypeConstraint.getFullType(reference);
		if (element == null) {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_InvalidSource,
					PackageNameHelper.getFullTypeName(info.libraryElement())));
			return false;
		}
		if (!isAdaptable(element)) {
			final DataType elementType = TypeConstraint.getFullType(element);
			if (elementType == null) {
				handleInvalidType(info, element);
				return false;
			}
			if (!LinkConstraints.typeCheck(element, reference) || (element.isIsInput()
					&& !(element instanceof final VarDeclaration varDeclaration && varDeclaration.isInOutVar())
					&& !constraint.isAssignableFrom(elementType))) {
				handleConflictingTypes(info, element, constraint);
				return false;
			}
			return true;
		}

		if (!getOrDefaultConstraint(info, element).isValidDestination(reference)) {
			handleConflictingTypes(info, element, constraint);
			return false;
		}

		if (!active.add(element)) {
			return true;
		}
		try {
			boolean result = element.getInputConnections().isEmpty();
			for (final Connection connection : element.getInputConnections()) {
				result |= traverseLeft(info, connection.getSource(), reference, active);
			}
			if (result) {
				getOrCreateConstraint(info, element).addDestination(reference);
			}
			return result;
		} finally {
			active.remove(element);
		}
	}

	protected boolean traverseRight(final LibraryElementInfo info, final IInterfaceElement element,
			final IInterfaceElement reference, final Set<IInterfaceElement> active) {
		final DataType constraint = TypeConstraint.getFullType(reference);
		if (element == null) {
			errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_InvalidDestination,
					PackageNameHelper.getFullTypeName(info.libraryElement())));
			return false;
		}
		if (!isAdaptable(element)) {
			final DataType elementType = TypeConstraint.getFullType(element);
			if (elementType == null) {
				handleInvalidType(info, element);
				return false;
			}
			if (!LinkConstraints.typeCheck(reference, element)) {
				handleConflictingTypes(info, element, constraint);
				return false;
			}
			return true;
		}

		if (!getOrDefaultConstraint(info, element).isValidSource(reference)) {
			handleConflictingTypes(info, element, constraint);
			return false;
		}

		if (!active.add(element)) {
			return true;
		}
		try {
			boolean result = element.getOutputConnections().isEmpty();
			for (final Connection connection : element.getOutputConnections()) {
				result |= traverseRight(info, connection.getDestination(), reference, active);
			}
			if (result) {
				getOrCreateConstraint(info, element).addSource(reference);
			}
			return result;
		} finally {
			active.remove(element);
		}
	}

	private TypeConstraint getOrCreateConstraint(final LibraryElementInfo info, final IInterfaceElement element) {
		return constraints.computeIfAbsent(info, _ -> new HashMap<>()).computeIfAbsent(constraintElement(element),
				TypeConstraint::new);
	}

	private TypeConstraint getOrDefaultConstraint(final LibraryElementInfo info, final IInterfaceElement element) {
		final IInterfaceElement target = constraintElement(element);
		return constraints.getOrDefault(info, Map.of()).getOrDefault(target, new TypeConstraint(target));
	}

	private static IInterfaceElement constraintElement(final IInterfaceElement element) {
		if (element instanceof final VarDeclaration variable && variable.isInOutVar() && !variable.isIsInput()) {
			return variable.getInOutVarOpposite();
		}
		return element;
	}

	private void checkConstraints(final LibraryElementInfo info,
			final Map<IInterfaceElement, TypeConstraint> infoConstraints) {
		infoConstraints.forEach((element, constraint) -> checkConstraint(info, element, constraint));
	}

	private void checkConstraint(final LibraryElementInfo info, final IInterfaceElement element,
			final TypeConstraint constraint) {
		final var commonType = constraint.getCommonType();
		if (commonType == null) {
			handleConflictingTypes(info, element);
		} else if (TypeConstraint.isGeneric(commonType.type()) && !TypeConstraint.isGeneric(element.getType())) {
			handleGenericChange(info, element, commonType.type());
		} else if (!changes && !commonType.equalsFullType(element)) {
			changes = true;
		}
	}

	@Override
	protected void createCommands(final IMarker[] markers, final IProgressMonitor monitor) throws CoreException {
		constraints.forEach(ChangeUntypedSubAppPinTypeMarkerResolution::createCommands);
	}

	private static void createCommands(final LibraryElementInfo info,
			final Map<IInterfaceElement, TypeConstraint> infoConstraints) {
		infoConstraints.forEach((element, constraint) -> createCommand(element, constraint, info));
	}

	private static void createCommand(final IInterfaceElement element, final TypeConstraint constraint,
			final LibraryElementInfo info) {
		final var commonType = constraint.getCommonType();
		if (commonType == null
				|| (TypeConstraint.isGeneric(commonType.type()) && !TypeConstraint.isGeneric(element.getType()))) {
			return;
		}
		if (!Objects.equals(element.getType(), commonType.type())) {
			info.commands().add(ChangeDataTypeCommand.forDataType(element, commonType.type()));
		}
		if (element instanceof final VarDeclaration varDeclaration
				&& !Objects.equals(varDeclaration.isArray() ? varDeclaration.getArraySizeString() : null,
						commonType.arraySize())) {
			info.commands().add(ChangeArraySizeCommand.forArraySize(varDeclaration, commonType.arraySize()));
		}
	}

	private void handleInvalidType(final LibraryElementInfo info, final IInterfaceElement element) {
		errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_InvalidType,
				element.getQualifiedName(), PackageNameHelper.getFullTypeName(info.libraryElement())));
	}

	private void handleConflictingTypes(final LibraryElementInfo info, final IInterfaceElement element) {
		errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ConflictingTypes,
				element.getQualifiedName(), PackageNameHelper.getFullTypeName(info.libraryElement())));
	}

	private void handleConflictingTypes(final LibraryElementInfo info, final IInterfaceElement element,
			final DataType constraint) {
		errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ConflictingTypes2,
				PackageNameHelper.getFullTypeName(constraint), element.getFullTypeName(), element.getQualifiedName(),
				PackageNameHelper.getFullTypeName(info.libraryElement())));
	}

	private void handleGenericChange(final LibraryElementInfo info, final IInterfaceElement element,
			final DataType newType) {
		errors.add(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_GenericChange,
				PackageNameHelper.getFullTypeName(newType), element.getFullTypeName(), element.getQualifiedName(),
				PackageNameHelper.getFullTypeName(info.libraryElement())));
	}

	private static boolean isAdaptable(final IInterfaceElement element) {
		return element != null && element.eContainer() == element.getInterfaceList()
				&& element.getBlockFBNetworkElement() instanceof UntypedSubApp;
	}

	private static boolean showErrorDialog(final Collection<String> conflicts, final boolean changes) {
		if (Display.getCurrent() != null && PlatformUI.isWorkbenchRunning()
				&& PlatformUI.getWorkbench().getActiveWorkbenchWindow() != null) {
			if (changes) {
				final ErrorDialog dialog = new ErrorDialog(conflicts,
						PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(),
						Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ErrorDialogMessage, MessageDialog.CONFIRM,
						0, Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ProceedButton,
						IDialogConstants.CANCEL_LABEL);
				return dialog.open() == 0;
			}
			new ErrorDialog(conflicts, PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(),
					Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ErrorDialogMessageNoChanges,
					MessageDialog.ERROR, 0, IDialogConstants.CANCEL_LABEL).open();
			return false;
		}
		ILog.get().warn(MessageFormat.format(Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ErrorMessage,
				String.join("\n", conflicts))); //$NON-NLS-1$
		return changes;
	}

	protected Map<LibraryElementInfo, Map<IInterfaceElement, TypeConstraint>> getConstraints() {
		return constraints;
	}

	@Override
	protected Command createCommand(final Connection element, final IProgressMonitor monitor) {
		return null;
	}

	@Override
	protected boolean isApplicable(final IMarker marker) {
		return isApplicableMarker(marker);
	}

	static boolean isApplicableMarker(final IMarker marker) {
		return FordiacErrorMarker.getCode(marker) == LibraryElementValidator.CONNECTION__VALIDATE_TYPE_MISMATCH
				&& isApplicableMarkerData(FordiacErrorMarker.getData(marker));
	}

	private static boolean isApplicableMarkerData(final String[] data) {
		return data.length == 6 && !(isGenericTypeName(data[0]) && isGenericTypeName(data[1]))
				&& (isAdaptableMarkerEndpoint(data[2], data[4]) ^ isAdaptableMarkerEndpoint(data[3], data[5]));
	}

	private static boolean isGenericTypeName(final String name) {
		return GenericTypes.getAllGenericTypes().stream().anyMatch(type -> type.getName().equalsIgnoreCase(name));
	}

	private static boolean isAdaptableMarkerEndpoint(final String owner, final String container) {
		return UNTYPED_SUB_APP_CLASS_URI_STRING.equals(owner) && INTERFACE_LIST_CLASS_URI_STRING.equals(container);
	}

	@Override
	public String getLabel() {
		return Messages.ChangeUntypedSubAppPinTypeMarkerResolution_Label;
	}

	@Override
	public String getDescription() {
		return Messages.ChangeUntypedSubAppPinTypeMarkerResolution_Description;
	}

	@Override
	public Image getImage() {
		return null;
	}

	private static class ErrorDialog extends MessageDialog {
		private final Collection<String> conflicts;

		public ErrorDialog(final Collection<String> conflicts, final Shell parentShell, final String dialogMessage,
				final int dialogImageType, final int defaultIndex, final String... dialogButtonLabels) {
			super(parentShell, Messages.ChangeUntypedSubAppPinTypeMarkerResolution_ErrorDialogTitle, null,
					dialogMessage, dialogImageType, defaultIndex, dialogButtonLabels);
			this.conflicts = conflicts;
		}

		@Override
		protected Control createCustomArea(final Composite parent) {
			final TableViewer viewer = new TableViewer(parent, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
			final Table table = viewer.getTable();
			final TableColumn column = new TableColumn(table, SWT.NONE);
			final Image errorImage = PlatformUI.getWorkbench().getSharedImages()
					.getImage(ISharedImages.IMG_OBJS_ERROR_TSK);
			viewer.setContentProvider(ArrayContentProvider.getInstance());
			viewer.setLabelProvider(new LabelProvider() {
				@Override
				public Image getImage(final Object element) {
					return errorImage;
				}
			});
			viewer.setInput(conflicts);
			column.pack();
			GridDataFactory.fillDefaults().grab(true, true).hint(500, 160).applyTo(table);
			return table;
		}
	}
}
