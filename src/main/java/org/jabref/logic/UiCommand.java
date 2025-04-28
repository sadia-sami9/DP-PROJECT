//package org.jabref.logic;
//
//import java.util.List;
//
//import org.jabref.logic.importer.ParserResult;
//
//public sealed interface UiCommand {
//    record BlankWorkspace() implements UiCommand { }
//
//    record JumpToEntryKey(String citationKey) implements UiCommand { }
//
//    record OpenDatabases(List<ParserResult> parserResults) implements UiCommand { }
//
//    record AutoSetFileLinks(List<ParserResult> parserResults) implements UiCommand { }
//}
//Extended one
package org.jabref.logic;

import java.util.List;
import org.jabref.logic.importer.ParserResult;

/**
 * Extended UiCommand Interface with Undo Capability
 */
public sealed interface UiCommand permits BlankWorkspace, JumpToEntryKey, OpenDatabases, AutoSetFileLinks {
    /**
     * Executes the command.
     */
    void execute();

    /**
     * Undoes the command.
     * Default: unsupported unless overridden.
     */
    default void undo() {
        throw new UnsupportedOperationException("Undo not supported for this command.");
    }

    /**
     * Whether the command supports undo.
     * Default: false.
     */
    default boolean isUndoable() {
        return false;
    }

    // --- Existing Commands Now Implementing UiCommand Behavior ---

    record BlankWorkspace() implements UiCommand {
        @Override
        public void execute() {
            // Blank workspace logic (implementation needed)
        }
    }

    record JumpToEntryKey(String citationKey) implements UiCommand {
        private String previousKey; // For undo tracking (example)

        @Override
        public void execute() {
            // Jump to the entry with citationKey
            // Save previous state here if needed for undo
        }

        @Override
        public void undo() {
            // Logic to jump back to previousKey
        }

        @Override
        public boolean isUndoable() {
            return true;
        }
    }

    record OpenDatabases(List<ParserResult> parserResults) implements UiCommand {
        @Override
        public void execute() {
            // Logic to open databases
        }
    }

    record AutoSetFileLinks(List<ParserResult> parserResults) implements UiCommand {
        @Override
        public void execute() {
            // Logic to auto-set file links
        }
    }
}
