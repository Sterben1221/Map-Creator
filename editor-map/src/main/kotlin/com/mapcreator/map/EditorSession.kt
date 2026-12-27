package com.mapcreator.map

import com.mapcreator.core.Project

/**
 * Estado de edición con deshacer/rehacer. Como Project es inmutable, cada paso guarda una referencia:
 * las partes que no cambiaron (texturas, mallas) se comparten entre versiones y casi no ocupan memoria extra.
 */
class EditorSession(initial: Project, private val maxSteps: Int = 80) {
    private class Step(val label: String, val project: Project, val selection: Set<String>)
    private val undo = ArrayDeque<Step>(); private val redo = ArrayDeque<Step>()
    private var gesture: Step? = null

    var project: Project = initial; private set
    var selection: Set<String> = emptySet(); private set
    /** Cambia con cada edición; el guardado automático lo usa para saber si hay novedades. */
    var revision = 0L; private set
    var onChange: (() -> Unit)? = null

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    val undoLabel get() = undo.lastOrNull()?.label
    val redoLabel get() = redo.lastOrNull()?.label

    private fun push(s: Step) { undo.addLast(s); if (undo.size > maxSteps) undo.removeFirst(); redo.clear() }

    fun edit(label: String, newSelection: Set<String>? = null, f: (Project) -> Project) {
        endGesture()
        val before = Step(label, project, selection); val next = f(project)
        if (next === project && (newSelection == null || newSelection == selection)) return
        if (next !== project) { push(before); project = next; revision++ }
        select(newSelection ?: selection)
    }

    /** Un gesto (arrastrar, pintar) agrupa muchos cambios en un único paso de deshacer. */
    fun gesture(label: String, f: (Project) -> Project) {
        if (gesture == null) gesture = Step(label, project, selection)
        val next = f(project)
        if (next !== project) { project = next; revision++; select(selection) }
    }
    fun endGesture() { val g = gesture ?: return; gesture = null; if (g.project !== project) { push(g); onChange?.invoke() } }
    /** Abandona el gesto en curso y vuelve a como estaba todo al empezarlo. */
    fun cancelGesture() { val g = gesture ?: return; gesture = null; project = g.project; revision++; select(g.selection) }
    val inGesture get() = gesture != null

    fun select(ids: Set<String>) {
        selection = if (ids.isEmpty()) ids else { val p = project; ids.filterTo(LinkedHashSet()) { id -> id in p.objectMap || p.collisions.any { it.id == id } || p.markers.any { it.id == id } } }
        onChange?.invoke()
    }

    fun undo(): String? { endGesture(); if (undo.isEmpty()) return null; val s = undo.removeAt(undo.size - 1); redo.addLast(Step(s.label, project, selection)); project = s.project; revision++; select(s.selection); return s.label }
    fun redo(): String? { endGesture(); if (redo.isEmpty()) return null; val s = redo.removeAt(redo.size - 1); undo.addLast(Step(s.label, project, selection)); project = s.project; revision++; select(s.selection); return s.label }
    /** Libera el historial cuando el sistema avisa que falta memoria. */
    fun trimHistory(keep: Int) { while (undo.size > keep) undo.removeFirst(); redo.clear(); onChange?.invoke() }
}
