/*******************************************************************************
 * Copyright (c) 2025, 2026 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Sebastian Hollersbacher - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.bulkeditor.ui;

import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.fordiac.ide.bulkeditor.Messages;
import org.eclipse.fordiac.ide.bulkeditor.editors.BulkEditorHelper;
import org.eclipse.fordiac.ide.model.IdentifierVerifier;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.DirectlyDerivedType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.InternalAttributeDeclarations;
import org.eclipse.fordiac.ide.model.helpers.ImportHelper;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.libraryElement.Application;
import org.eclipse.fordiac.ide.model.libraryElement.AttributeDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.AutomationSystem;
import org.eclipse.fordiac.ide.model.libraryElement.BasicFBType;
import org.eclipse.fordiac.ide.model.libraryElement.CFBInstance;
import org.eclipse.fordiac.ide.model.libraryElement.ConfigurableObject;
import org.eclipse.fordiac.ide.model.libraryElement.Connection;
import org.eclipse.fordiac.ide.model.libraryElement.FB;
import org.eclipse.fordiac.ide.model.libraryElement.FBType;
import org.eclipse.fordiac.ide.model.libraryElement.FunctionFBType;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.INamedElement;
import org.eclipse.fordiac.ide.model.libraryElement.Import;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleFBType;
import org.eclipse.fordiac.ide.model.libraryElement.StructManipulator;
import org.eclipse.fordiac.ide.model.libraryElement.SubAppType;
import org.eclipse.fordiac.ide.model.libraryElement.TypedSubApp;
import org.eclipse.fordiac.ide.model.libraryElement.UntypedSubApp;
import org.eclipse.fordiac.ide.model.search.types.ISearchChildrenProvider;
import org.eclipse.fordiac.ide.model.typelibrary.AttributeTypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.ui.widgets.AttributeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.DataTypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.ImportContentProposal;
import org.eclipse.fordiac.ide.model.ui.widgets.TypeSelectionProposalProvider;
import org.eclipse.fordiac.ide.ui.FordiacMessages;
import org.eclipse.fordiac.ide.ui.imageprovider.FordiacImage;
import org.eclipse.fordiac.ide.ui.widget.nattable.NatTableWidgetFactory;
import org.eclipse.jface.bindings.keys.KeyStroke;
import org.eclipse.jface.fieldassist.ContentProposal;
import org.eclipse.jface.fieldassist.ContentProposalAdapter;
import org.eclipse.jface.fieldassist.IContentProposalProvider;
import org.eclipse.jface.fieldassist.TextContentAdapter;
import org.eclipse.jface.viewers.CheckboxTreeViewer;
import org.eclipse.jface.viewers.IColorProvider;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.widgets.WidgetFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.dialogs.CheckedTreeSelectionDialog;

public class AddAttributeTreeSelectionDialog extends CheckedTreeSelectionDialog {

	private final AttributeDeclaration fixedDeclaration;
	private final TypeLibrary typeLibrary;
	private final Set<Object> disabledElements;

	private Text nameText = null;
	private Text typeText = null;
	private Text commentText = null;
	private Text valueText = null;

	private String name = null;
	private DataType type;
	private AttributeDeclaration declaration;
	private AttributeTypeEntry proposedEntry;
	private String freeType = ""; //$NON-NLS-1$
	private List<ConfigurableObject> targets = List.of();
	private String comment = ""; //$NON-NLS-1$
	private String value = ""; //$NON-NLS-1$

	public AddAttributeTreeSelectionDialog(final Shell shell, final Collection<EObject> initial,
			final ISearchChildrenProvider childProv, final AttributeDeclaration fixedDeclaration, final IProject project,
			final Set<Object> disabledElements) {
		super(shell, new DisabledElementsLabelProvider(disabledElements),
				new AttributeTreeContentProvider(childProv, fixedDeclaration, disabledElements));
		this.setInput(initial.toArray(EObject[]::new));
		this.fixedDeclaration = fixedDeclaration;
		this.typeLibrary = TypeLibraryManager.INSTANCE.getTypeLibrary(project);
		this.disabledElements = disabledElements;
		setValidator(this::validate);
	}

	private IStatus validate(final Object[] selection) {
		targets = Arrays.stream(selection).filter(ConfigurableObject.class::isInstance).map(ConfigurableObject.class::cast)
				.filter(target -> !disabledElements.contains(target) && !BulkEditorHelper.isReadOnly(target)).toList();
		if (fixedDeclaration == null && nameText == null) {
			return Status.error(Messages.AddElementDialog_EmptyName);
		}
		name = fixedDeclaration != null ? PackageNameHelper.getFullTypeName(fixedDeclaration) : nameText.getText();
		if (fixedDeclaration != null) {
			declaration = fixedDeclaration;
		} else if (!resolveDeclaration()) {
			return Status.error(Messages.AddElementDialog_AmbiguousName);
		}
		if (name.isBlank()) {
			return Status.error(Messages.AddElementDialog_EmptyName);
		}
		if (InternalAttributeDeclarations.getInternalAttributeByName(name) != null) {
			return Status.error(MessageFormat.format(
					org.eclipse.fordiac.ide.gef.Messages.AttributeSection_NameReservedKeyWord, name));
		}
		if (declaration == null) {
			final var error = IdentifierVerifier.verifyIdentifier(name);
			if (error.isPresent()) {
				return Status.error(error.get());
			}
			type = freeType.isBlank() ? ElementaryTypes.STRING
					: typeLibrary.getDataTypeLibrary().getTypeIfExists(freeType);
			if (type == null) {
				return Status.error(MessageFormat.format(Messages.AddElementDialog_InvalidType, freeType));
			}
		} else {
			type = declaration.getType();
		}
		if (targets.isEmpty()) {
			return Status.error(Messages.AddElementDialog_InvalidSelection);
		}
		for (final ConfigurableObject target : targets) {
			if (declaration != null && (!declaration.isValidObject(target)
					|| !isAvailable(declaration.getTypeEntry(), target))) {
				return Status.error(MessageFormat.format(Messages.AddElementDialog_InvalidTarget, getName(target)));
			}
			if (target.getAttribute(name) != null || hasDeclaration(target, declaration)) {
				return Status.error(MessageFormat.format(Messages.AddElementDialog_DuplicateName, getName(target)));
			}
		}
		return Status.OK_STATUS;
	}

	private boolean resolveDeclaration() {
		final AttributeTypeEntry entry;
		if (proposedEntry != null) {
			entry = proposedEntry;
		} else {
			entry = targets.isEmpty() ? lookupDeclaration(typeLibrary, name) : resolve(name, targets.getFirst());
		}
		declaration = entry != null ? entry.getType() : null;
		updateTypeField();
		for (final ConfigurableObject target : targets) {
			final AttributeTypeEntry resolved = resolve(name, target);
			if (resolved != entry && (proposedEntry == null || resolved != null)) {
				return false;
			}
		}
		return true;
	}

	private static AttributeTypeEntry lookupDeclaration(final TypeLibrary library, final String name) {
		final AttributeTypeEntry entry = library != null ? library.getAttributeTypeEntry(name) : null;
		return entry != null && !entry.hasError() ? entry : null;
	}

	private static boolean isAvailable(final TypeEntry entry, final EObject target) {
		return entry != null && lookupDeclaration(TypeLibraryManager.INSTANCE.getTypeLibraryFromContext(target),
				entry.getFullTypeName()) == entry;
	}

	private static AttributeTypeEntry resolve(final String candidate, final EObject target) {
		final TypeLibrary library = TypeLibraryManager.INSTANCE.getTypeLibraryFromContext(target);
		final String suffix = ImportHelper.PACKAGE_NAME_DELIMITER + candidate;
		final List<Import> imports = ImportHelper.getContainerImports(target).stream()
				.filter(imp -> imp.getImportedNamespace() != null)
				.map(imp -> matchDeclarationSpelling(imp, suffix)).toList();
		return ImportHelper.resolveImport(candidate, PackageNameHelper.getContainerPackageName(target), imports,
				name -> lookupDeclaration(library, name), _ -> null);
	}

	private static Import matchDeclarationSpelling(final Import imp, final String suffix) {
		final String namespace = imp.getImportedNamespace();
		final int start = namespace.length() - suffix.length();
		if (namespace.endsWith(suffix) || !namespace.regionMatches(true, start, suffix, 0, suffix.length())) {
			return imp;
		}
		// Adapt the explicit import for this lookup only, preserving the model and the usual import precedence.
		final Import match = LibraryElementFactory.eINSTANCE.createImport();
		match.setImportedNamespace(namespace.substring(0, start) + suffix);
		return match;
	}

	private static boolean hasDeclaration(final ConfigurableObject target, final AttributeDeclaration candidate) {
		if (candidate == null) {
			return false;
		}
		final String fullName = PackageNameHelper.getFullTypeName(candidate);
		return target.getAttributes().stream().anyMatch(attribute -> fullName.equalsIgnoreCase(attribute.getName())
				|| attribute.getAttributeDeclaration() != null
						&& fullName.equalsIgnoreCase(PackageNameHelper.getFullTypeName(attribute.getAttributeDeclaration())));
	}

	private void updateTypeField() {
		if (declaration != null) {
			typeText.setEnabled(false);
			typeText.setMessage(PackageNameHelper.getFullTypeName(declaration));
			if (!typeText.getText().isEmpty()) {
				typeText.setText(""); //$NON-NLS-1$
			}
		} else if (!typeText.getEnabled()) {
			typeText.setMessage(ElementaryTypes.STRING.getName());
			typeText.setText(freeType);
			typeText.setEnabled(true);
		}
	}

	@Override
	protected CheckboxTreeViewer createTreeViewer(final Composite parent) {
		final CheckboxTreeViewer treeViewer = super.createTreeViewer(parent);
		treeViewer.addCheckStateListener(event -> {
			if (disabledElements.contains(event.getElement())) {
				treeViewer.setChecked(event.getElement(), !event.getChecked());
			}
			updateOKStatus();
		});
		return treeViewer;
	}

	@Override
	protected void computeResult() {
		setResult(targets);
		comment = commentText.getText();
		value = valueText.getText();
	}

	@Override
	protected Control createDialogArea(final Composite parent) {
		final Composite composite = (Composite) super.createDialogArea(parent);

		final Composite attributeComposite = WidgetFactory.composite(SWT.NONE).layout(new GridLayout(2, false))
				.layoutData(new GridData(SWT.FILL, SWT.CENTER, true, false)).create(composite);

		if (fixedDeclaration != null) {
			WidgetFactory.label(0).text(FordiacMessages.Name).create(attributeComposite);
			WidgetFactory.text(SWT.BORDER).layoutData(new GridData(SWT.FILL, SWT.CENTER, true, true)).enabled(false)
					.text(PackageNameHelper.getFullTypeName(fixedDeclaration)).create(attributeComposite);
		} else {
			WidgetFactory.label(0).text(FordiacMessages.Name).create(attributeComposite);
			nameText = WidgetFactory.text(SWT.BORDER).layoutData(new GridData(SWT.FILL, SWT.CENTER, true, true))
					.create(attributeComposite);
			nameText.addModifyListener(_ -> {
				proposedEntry = null;
				updateOKStatus();
			});
			installNameProposals();

			WidgetFactory.label(0).text(FordiacMessages.Type).create(attributeComposite);
			typeText = WidgetFactory.text(SWT.BORDER).layoutData(new GridData(SWT.FILL, SWT.CENTER, true, true))
					.create(attributeComposite);
			typeText.setMessage(ElementaryTypes.STRING.getName());
			typeText.addModifyListener(_ -> {
				if (typeText.getEnabled()) {
					freeType = typeText.getText();
					updateOKStatus();
				}
			});

			final IContentProposalProvider proposalProvider = new TypeSelectionProposalProvider(
					() -> typeLibrary, DataTypeSelectionContentProvider.INSTANCE);
			final ContentProposalAdapter adapter = new ContentProposalAdapter(typeText, new TextContentAdapter(),
					proposalProvider, KeyStroke.getInstance(SWT.CTRL, SWT.SPACE),
					NatTableWidgetFactory.getActivationChars());
			adapter.setProposalAcceptanceStyle(ContentProposalAdapter.PROPOSAL_REPLACE);
		}
		WidgetFactory.label(0).text(FordiacMessages.Comment).create(attributeComposite);
		commentText = WidgetFactory.text(SWT.BORDER).layoutData(new GridData(SWT.FILL, SWT.CENTER, true, true))
				.create(attributeComposite);

		WidgetFactory.label(0).text(FordiacMessages.InitialValue).create(attributeComposite);
		valueText = WidgetFactory.text(SWT.BORDER).layoutData(new GridData(SWT.FILL, SWT.CENTER, true, true))
				.create(attributeComposite);
		return composite;
	}

	private TypeLibrary getProposalLibrary() {
		return targets.isEmpty() ? typeLibrary : TypeLibraryManager.INSTANCE.getTypeLibraryFromContext(targets.getFirst());
	}

	private void installNameProposals() {
		final var provider = new TypeSelectionProposalProvider(this::getProposalLibrary,
				AttributeSelectionContentProvider.INSTANCE,
				entry -> entry.getType() instanceof final AttributeDeclaration candidate
						&& targets.stream().allMatch(target -> candidate.isValidObject(target) && isAvailable(entry, target))) {
			@Override
			protected ContentProposal createProposal(final TypeEntry entry) {
				// Use the short name only when it is unambiguous in every selected target.
				final String shortName = entry.getTypeName();
				if (InternalAttributeDeclarations.getInternalAttributeByName(shortName) != null) {
					return super.createProposal(entry);
				}
				for (final ConfigurableObject target : targets) {
					final AttributeTypeEntry existing = resolve(shortName, target);
					if (target.getAttribute(shortName) != null || (existing != null && existing != entry)) {
						return super.createProposal(entry);
					}
				}
				return new ImportContentProposal(shortName, shortName, entry.getFullTypeName(), entry.getFullTypeName());
			}
		};
		final var adapter = new ContentProposalAdapter(nameText, new TextContentAdapter(), provider,
				KeyStroke.getInstance(SWT.CTRL, SWT.SPACE), null);
		adapter.setProposalAcceptanceStyle(ContentProposalAdapter.PROPOSAL_REPLACE);
		adapter.addContentProposalListener(proposal -> {
			final String fullName = proposal instanceof final ImportContentProposal imported
					? imported.getImportedNamespace() : proposal.getContent();
			proposedEntry = lookupDeclaration(getProposalLibrary(), fullName);
			updateOKStatus();
		});
	}

	public String getAttributeName() {
		return name;
	}

	public DataType getAttributeType() {
		return type;
	}

	public AttributeDeclaration getAttributeDeclaration() {
		return declaration;
	}

	public List<ConfigurableObject> getTargets() {
		return targets;
	}

	public String getAttributeComment() {
		return comment;
	}

	public String getAttributeValue() {
		return value;
	}

	private static String getName(final Object element) {
		if (element instanceof final INamedElement namedElement) {
			return namedElement.getName();
		}
		if (element instanceof final Connection conn) {
			return conn.getSource().getName() + " -> " + conn.getDestination().getName(); //$NON-NLS-1$
		}
		return element.toString();
	}

	private static class DisabledElementsLabelProvider extends LabelProvider implements IColorProvider {
		public final Set<Object> disabledElements;

		public DisabledElementsLabelProvider(final Set<Object> disabledElements) {
			this.disabledElements = disabledElements;
		}

		@Override
		public String getText(final Object element) {
			return getName(element);
		}

		@Override
		public Image getImage(final Object element) {
			return switch (element) {
			case final UntypedSubApp _ -> FordiacImage.ICON_SUB_APP.getImage();
			case final TypedSubApp _ -> FordiacImage.ICON_SUB_APP_TYPE.getImage();
			case final SubAppType _ -> FordiacImage.ICON_SUB_APP_TYPE.getImage();
			case final FunctionFBType _ -> FordiacImage.ICON_FUNCTION.getImage();
			case final StructManipulator _ -> FordiacImage.ICON_SIFB.getImage();
			case final IInterfaceElement _ -> FordiacImage.ICON_INTERFACE_LIST.getImage();
			case final Connection _ -> FordiacImage.ICON_HIDE_DATA.getImage();
			case final AutomationSystem _ -> FordiacImage.ICON_SYSTEM.getImage();
			case final Application _ -> FordiacImage.ICON_APPLICATION.getImage();
			case final CFBInstance _ -> FordiacImage.ICON_COMPOSITE_FB.getImage();
			case final FB _ -> FordiacImage.ICON_FB.getImage();
			case final SimpleFBType _ -> FordiacImage.ICON_SIMPLE_FB.getImage();
			case final BasicFBType _ -> FordiacImage.ICON_BASIC_FB.getImage();
			case final FBType _ -> FordiacImage.ICON_FB_TYPE.getImage();
			case final AttributeDeclaration _ -> FordiacImage.ICON_ATTRIBUTE_DECLARATION.getImage();
			case final DataType _ -> FordiacImage.ICON_DATA_TYPE.getImage();
			default -> super.getImage(element);
			};
		}

		@Override
		public Color getForeground(final Object element) {
			if (disabledElements.contains(element)) {
				return Display.getCurrent().getSystemColor(SWT.COLOR_GRAY);
			}
			return null;
		}

		@Override
		public Color getBackground(final Object element) {
			return null;
		}
	}

	private static class AttributeTreeContentProvider implements ITreeContentProvider {
		private final ISearchChildrenProvider childProv;
		private final AttributeDeclaration fixedDeclaration;
		private final Set<Object> disabledElements;

		public AttributeTreeContentProvider(final ISearchChildrenProvider childProv,
				final AttributeDeclaration fixedDeclaration, final Set<Object> disabledElements) {
			this.childProv = childProv;
			this.fixedDeclaration = fixedDeclaration;
			this.disabledElements = disabledElements;
		}

		@Override
		public boolean hasChildren(final Object element) {
			if (element instanceof DirectlyDerivedType) {
				return false;
			}
			if (element instanceof IInterfaceElement) {
				return false;
			}
			if (element instanceof final UntypedSubApp untypedSubApp
					&& untypedSubApp.getSubAppNetwork().getNetworkElements().isEmpty()
					&& untypedSubApp.getInterface().getAllInterfaceElements().findAny().isEmpty()) {
				return false;
			}
			if (element instanceof final EObject eObject) {
				return childProv.hasChildren(eObject);
			}
			return false;
		}

		@Override
		public Object getParent(final Object element) {
			return switch (element) {
			case final EObject eobj -> {
				EObject current = eobj.eContainer();
				while (!(current instanceof ConfigurableObject)) {
					current = current.eContainer();
				}
				yield current;
			}
			default -> null;
			};
		}

		@Override
		public Object[] getElements(final Object inputElement) {
			return markDisabled((Object[]) inputElement);
		}

		@Override
		public Object[] getChildren(final Object parentElement) {
			if (parentElement instanceof final EObject eObject) {
				return markDisabled(childProv.getChildren(eObject).filter(ConfigurableObject.class::isInstance).toArray());
			}
			return new Object[0];
		}

		private Object[] markDisabled(final Object[] elements) {
			for (final Object element : elements) {
				if (!(element instanceof final ConfigurableObject target) || BulkEditorHelper.isReadOnly(target)
						|| hasDeclaration(target, fixedDeclaration)
						|| fixedDeclaration != null && !fixedDeclaration.isValidObject(target)) {
					disabledElements.add(element);
				}
			}
			return elements;
		}
	}
}
