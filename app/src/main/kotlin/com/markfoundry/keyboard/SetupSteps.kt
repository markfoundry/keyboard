package com.markfoundry.keyboard

/** The guided set-up card at the top of Settings, as plain functions of what the phone says. */
object SetupSteps {
    enum class Step(val title: String, val body: String, val action: String) {
        ENABLE("Turn on the keyboard", "Switch on Keyboard in your phone's keyboard list, then come back.", "Open keyboard list"),
        CHOOSE("Choose it", "Pick Keyboard in the list that appears.", "Choose this keyboard"),
        TRY("Try it", "Tap the box below and type a few words.", "Start typing"),
    }

    /** [chosen] means turned on and the selected keyboard; [typed] is the saved "typed once" flag. */
    data class State(val enabled: Boolean, val chosen: Boolean, val typed: Boolean) {
        fun done(step: Step) = when (step) { Step.ENABLE -> enabled; Step.CHOOSE -> chosen; Step.TRY -> typed }
        /** The first step not done yet, or null when all three are. */
        val current: Step? get() = Step.entries.firstOrNull { !done(it) }
        /** All done: the card shrinks to a "Keyboard is ready" row. */
        val ready: Boolean get() = current == null
    }

    fun state(enabled: Boolean, selected: Boolean, typedOnce: Boolean) = State(enabled, enabled && selected, typedOnce)

    /** What a screen reader says for a step's row: its place, its name, and its state (the next one also says what to do). */
    fun describe(step: Step, state: State): String {
        val place = "Step ${step.ordinal + 1} of ${Step.entries.size}. ${step.title}."
        return when {
            state.done(step) -> "$place Done."
            step == state.current -> "$place Next. ${step.body}"
            else -> "$place Not done yet."
        }
    }

    /**
     * What to save as the "typed once" flag the first time Settings looks, or null when it has looked before. A phone that
     * already has this keyboard turned on and selected was set up by an earlier version, so it never sees the steps. A new
     * install is not set up yet and starts at false: the saved false is also what stops the same rule skipping its Try it
     * step later, once it has turned the keyboard on and chosen it.
     */
    fun firstLook(known: Boolean, enabled: Boolean, selected: Boolean): Boolean? = if (known) null else enabled && selected

    /**
     * Whether text just entered in the Try it field counts as typing on this keyboard: it was added (not deleted), by a
     * finger in the field, while this keyboard is the selected one, so a paste from another keyboard or a restored field
     * does not.
     */
    fun countsAsTyped(typedAlready: Boolean, selected: Boolean, focused: Boolean, added: Int) =
        !typedAlready && selected && focused && added > 0
}
