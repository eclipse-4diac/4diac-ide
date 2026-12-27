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
 *   Michael Oberlehner - initial implementation and/or documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.ant.ant;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.apache.tools.ant.BuildException;
import org.apache.tools.ant.Project;
import org.apache.tools.ant.Task;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.OperationCanceledException;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

public abstract class AbstractMarkerCheckTask extends Task {

	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private static final Comparator<DiagnosticOutput> DIAGNOSTIC_COMPARATOR = Comparator
			.comparing(DiagnosticOutput::resource)
			.thenComparing(DiagnosticOutput::line, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(DiagnosticOutput::severity)
			.thenComparing(DiagnosticOutput::message, Comparator.nullsLast(Comparator.naturalOrder()));

	private File reportFile;

	public final void setReportFile(final File reportFile) {
		this.reportFile = reportFile;
	}

	protected static IProject requireProject(final String projectName) {
		if (projectName == null || projectName.isBlank()) {
			throw new BuildException("Project name not specified!"); //$NON-NLS-1$
		}

		final IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject(projectName);
		if (!project.exists() || !project.isAccessible()) {
			throw new BuildException("Project named '" + projectName + "' not in workspace or not accessible"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return project;
	}

	protected static OperationCanceledException buildProject(final IProject project) {
		final var buildAborted = Import4diacProject.runFullBuild(project);
		Import4diacProject.waitBuilderJobsComplete();
		return buildAborted;
	}

	protected static List<IMarker> findProblemMarkers(final IResource resource, final int depth) {
		try {
			return Arrays.asList(resource.findMarkers(IMarker.PROBLEM, true, depth));
		} catch (final CoreException e) {
			throw new BuildException("Cannot get markers for " + resource.getFullPath().toPortableString(), e); //$NON-NLS-1$
		}
	}

	protected final void reportAndFail(final String task, final IProject project, final String system,
			final List<IMarker> markers, final OperationCanceledException buildAborted) {
		final List<DiagnosticOutput> diagnostics = markers.stream().map(AbstractMarkerCheckTask::toDiagnostic)
				.collect(Collectors.toCollection(ArrayList::new));

		if (buildAborted != null) {
			final String message = Objects.requireNonNullElse(buildAborted.getMessage(), "Build aborted"); //$NON-NLS-1$
			diagnostics.add(new DiagnosticOutput(DiagnosticSeverity.ERROR, message,
					project.getFullPath().toPortableString(), null));
		}
		diagnostics.sort(DIAGNOSTIC_COMPARATOR);

		final long errors = countSeverity(diagnostics, DiagnosticSeverity.ERROR);
		final long warnings = countSeverity(diagnostics, DiagnosticSeverity.WARNING);
		final long infos = countSeverity(diagnostics, DiagnosticSeverity.INFO);

		publishReport(new CheckOutput(task, project.getName(), system, errors == 0, errors, warnings, infos, diagnostics));

		if (errors != 0) {
			throw new BuildException(task + " failed with " + errors + " error(s)"); //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	protected final void reportSuccess(final String task, final IProject project) {
		if (reportFile != null) {
			publishReport(new CheckOutput(task, project.getName(), null, true, 0, 0, 0, List.of()));
		}
	}

	private static long countSeverity(final List<DiagnosticOutput> diagnostics, final DiagnosticSeverity severity) {
		return diagnostics.stream().filter(diagnostic -> diagnostic.severity() == severity).count();
	}

	private static DiagnosticOutput toDiagnostic(final IMarker marker) {
		final int line = marker.getAttribute(IMarker.LINE_NUMBER, -1);
		return new DiagnosticOutput(convertSeverity(marker.getAttribute(IMarker.SEVERITY, -1)),
				marker.getAttribute(IMarker.MESSAGE, null), marker.getResource().getFullPath().toPortableString(),
				line >= 0 ? Integer.valueOf(line) : null);
	}

	private static DiagnosticSeverity convertSeverity(final int severity) {
		return switch (severity) {
		case IMarker.SEVERITY_INFO -> DiagnosticSeverity.INFO;
		case IMarker.SEVERITY_WARNING -> DiagnosticSeverity.WARNING;
		case IMarker.SEVERITY_ERROR -> DiagnosticSeverity.ERROR;
		default -> DiagnosticSeverity.UNKNOWN;
		};
	}

	private void publishReport(final CheckOutput report) {
		final String json = GSON.toJson(report);
		log(json, Project.MSG_INFO);
		if (reportFile == null) {
			return;
		}

		try {
			final var path = reportFile.toPath();
			final var parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Files.writeString(path, json, StandardCharsets.UTF_8);
		} catch (final IOException e) {
			throw new BuildException("Cannot write check report to " + reportFile, e); //$NON-NLS-1$
		}
	}

	private record CheckOutput(int schemaVersion, String task, String project, String system, boolean success,
			long errors, long warnings, long infos, List<DiagnosticOutput> diagnostics) {

		// Increase this number when changing the schema.
		private static final int SCHEMA_VERSION = 1;

		private CheckOutput(final String task, final String project, final String system, final boolean success,
				final long errors, final long warnings, final long infos, final List<DiagnosticOutput> diagnostics) {
			this(SCHEMA_VERSION, task, project, system, success, errors, warnings, infos, diagnostics);
		}
	}

	private enum DiagnosticSeverity {
		ERROR, INFO, UNKNOWN, WARNING
	}

	private record DiagnosticOutput(DiagnosticSeverity severity, String message, String resource, Integer line) {
		// Data transfer object for JSON serialization
	}
}
