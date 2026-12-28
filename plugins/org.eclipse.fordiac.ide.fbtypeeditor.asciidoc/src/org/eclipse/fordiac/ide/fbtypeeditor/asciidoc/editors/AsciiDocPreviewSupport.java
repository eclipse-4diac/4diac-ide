/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Andrea Zoitl - initial API and implementation and/or initial documentation
 *******************************************************************************/

package org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.editors;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Path;
import org.eclipse.core.runtime.Platform;
import org.eclipse.mylyn.wikitext.parser.builder.HtmlDocumentBuilder;
import org.osgi.framework.Bundle;

final class AsciiDocPreviewSupport {
	private static final String PLUGIN_ID = "org.eclipse.fordiac.ide.fbtypeeditor.asciidoc"; //$NON-NLS-1$
	private static final String PREVIEW_CSS_PATH = "css/asciidoc-preview.css"; //$NON-NLS-1$
	private static final Map<String, String> ICON_PLACEHOLDERS = Map.of( //
			"__ICON_NOTE__", "icons/admonition_note.svg", //$NON-NLS-1$ //$NON-NLS-2$
			"__ICON_IMPORTANT__", "icons/admonition_important.svg", //$NON-NLS-1$ //$NON-NLS-2$
			"__ICON_TIP__", "icons/admonition_tip.svg", //$NON-NLS-1$ //$NON-NLS-2$
			"__ICON_CAUTION__", "icons/admonition_caution.svg", //$NON-NLS-1$ //$NON-NLS-2$
			"__ICON_WARNING__", "icons/admonition_warning.svg", //$NON-NLS-1$ //$NON-NLS-2$
			"__ICON_CODE__", "icons/code_block.svg" //$NON-NLS-1$ //$NON-NLS-2$
	);
	private static final String PREVIEW_CSS = loadPreviewCss();

	private AsciiDocPreviewSupport() {
		// Utility class
	}

	/**
	 * Creates an {@link HtmlDocumentBuilder} with Mylyn's built-in block styles
	 * suppressed so the plugin preview stylesheet has full control.
	 */
	static HtmlDocumentBuilder createDocumentBuilder(final Writer writer) {
		final HtmlDocumentBuilder builder = new HtmlDocumentBuilder(writer);
		builder.setSuppressBuiltInStyles(true);
		return builder;
	}

	/**
	 * Injects an optional {@code <base>} tag and the embedded preview stylesheet
	 * directly into the HTML {@code <head>} (avoiding XML-escaping of CSS selectors
	 * such as {@code >}).
	 */
	static String injectHeadContent(final String html, final String baseTag) {
		final StringBuilder headAddition = new StringBuilder();
		if (baseTag != null) {
			headAddition.append(baseTag);
		}
		if (!PREVIEW_CSS.isEmpty()) {
			headAddition.append("<style type=\"text/css\">\n").append(PREVIEW_CSS).append("\n</style>"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (headAddition.isEmpty()) {
			return html;
		}
		final String headClose = "</head>"; //$NON-NLS-1$
		final int closeIndex = html.indexOf(headClose);
		if (closeIndex >= 0) {
			return html.substring(0, closeIndex) + headAddition + html.substring(closeIndex);
		}
		final String headOpen = "<head>"; //$NON-NLS-1$
		final int openIndex = html.indexOf(headOpen);
		if (openIndex >= 0) {
			final int insertPos = openIndex + headOpen.length();
			return html.substring(0, insertPos) + headAddition + html.substring(insertPos);
		}
		return headAddition + html;
	}

	private static String loadPreviewCss() {
		final byte[] cssBytes = readBundleResource(PREVIEW_CSS_PATH);
		if (cssBytes == null) {
			return ""; //$NON-NLS-1$
		}
		String css = new String(cssBytes, StandardCharsets.UTF_8);
		for (final Map.Entry<String, String> entry : ICON_PLACEHOLDERS.entrySet()) {
			final byte[] svgBytes = readBundleResource(entry.getValue());
			final String replacement = (svgBytes != null)
					? "url(\"data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svgBytes) + "\")" //$NON-NLS-1$ //$NON-NLS-2$
					: "none"; //$NON-NLS-1$
			css = css.replace(entry.getKey(), replacement);
		}
		return css;
	}

	private static byte[] readBundleResource(final String path) {
		try {
			final Bundle bundle = Platform.getBundle(PLUGIN_ID);
			if (bundle != null) {
				try (InputStream is = FileLocator.openStream(bundle, new Path(path), false)) {
					return is.readAllBytes();
				}
			}
			try (InputStream is = AsciiDocPreviewSupport.class.getResourceAsStream("/" + path)) { //$NON-NLS-1$
				if (is != null) {
					return is.readAllBytes();
				}
			}
		} catch (final IOException e) {
			ILog.get().error("Failed to load AsciiDoc preview resource: " + path, e); //$NON-NLS-1$
		}
		return null;
	}
}
