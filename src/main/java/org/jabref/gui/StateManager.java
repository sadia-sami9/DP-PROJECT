package org.jabref.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.transformation.FilteredList;
import javafx.concurrent.Task;
import javafx.scene.Node;
import javafx.util.Pair;

import org.jabref.gui.ai.components.aichat.AiChatWindow;
import org.jabref.gui.edit.automaticfiededitor.LastAutomaticFieldEditorEdit;
import org.jabref.gui.search.SearchType;
import org.jabref.gui.sidepane.SidePaneType;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.DialogWindowState;
import org.jabref.gui.util.OptionalObjectProperty;
import org.jabref.logic.search.IndexManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.search.query.SearchQuery;

import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.EasyBinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This class manages the GUI-state of JabRef, including:
 *
 * <ul>
 *   <li>currently selected database</li>
 *   <li>currently selected group</li>
 *   <li>active search</li>
 *   <li>active number of search results</li>
 *   <li>focus owner</li>
 *   <li>dialog window sizes/positions</li>
 *   <li>opened AI chat window (controlled by {@link org.jabref.logic.ai.AiService})</li>
 * </ul>
 */
public class StateManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(StateManager.class);
    private final CustomLocalDragboard localDragboard = new CustomLocalDragboard();
    private final ObservableList<BibDatabaseContext> openDatabases = FXCollections.observableArrayList();
    private final OptionalObjectProperty<BibDatabaseContext> activeDatabase = OptionalObjectProperty.empty();
    private final OptionalObjectProperty<LibraryTab> activeTab = OptionalObjectProperty.empty();
    private final ObservableList<BibEntry> selectedEntries = FXCollections.observableArrayList();
    private final ObservableMap<String, ObservableList<GroupTreeNode>> selectedGroups = FXCollections.observableHashMap();
    private final ObservableMap<String, IndexManager> indexManagers = FXCollections.observableHashMap();
    private final OptionalObjectProperty<SearchQuery> activeSearchQuery = OptionalObjectProperty.empty();
    private final OptionalObjectProperty<SearchQuery> activeGlobalSearchQuery = OptionalObjectProperty.empty();
    private final StringProperty searchQueryProperty = new SimpleStringProperty();
    private final IntegerProperty searchResultSize = new SimpleIntegerProperty(0);
    private final IntegerProperty globalSearchResultSize = new SimpleIntegerProperty(0);
    private final OptionalObjectProperty<Node> focusOwner = OptionalObjectProperty.empty();
    private final ObservableList<Pair<BackgroundTask<?>, Task<?>>> backgroundTasksPairs = FXCollections.observableArrayList(task -> new Observable[] {task.getValue().progressProperty(), task.getValue().runningProperty()});
    private final ObservableList<Task<?>> backgroundTasks = EasyBind.map(backgroundTasksPairs, Pair::getValue);
    private final FilteredList<Task<?>> runningBackgroundTasks = new FilteredList<>(backgroundTasks, Task::isRunning);
    private final BooleanBinding anyTaskRunning = Bindings.createBooleanBinding(() -> !runningBackgroundTasks.isEmpty(), runningBackgroundTasks);
    private final EasyBinding<Boolean> anyTasksThatWillNotBeRecoveredRunning = EasyBind.reduce(backgroundTasksPairs, tasks -> tasks.anyMatch(task -> !task.getKey().willBeRecoveredAutomatically() && task.getValue().isRunning()));
    private final EasyBinding<Double> tasksProgress = EasyBind.reduce(backgroundTasksPairs, tasks -> tasks.map(Pair::getValue).filter(Task::isRunning).mapToDouble(Task::getProgress).average().orElse(1));
    private final ObservableMap<String, DialogWindowState> dialogWindowStates = FXCollections.observableHashMap();
    private final ObservableList<SidePaneType> visibleSidePanes = FXCollections.observableArrayList();
    private final ObjectProperty<LastAutomaticFieldEditorEdit> lastAutomaticFieldEditorEdit = new SimpleObjectProperty<>();
    private final ObservableList<String> searchHistory = FXCollections.observableArrayList();
    private final List<AiChatWindow> aiChatWindows = new ArrayList<>();
    private final BooleanProperty editorShowing = new SimpleBooleanProperty(false);
    private final EventBus eventBus;

    /**
     * Creates a new StateManager with the given EventBus
     *
     * @param eventBus The EventBus to use for publishing state change events
     */
    public StateManager(EventBus eventBus) {
        this.eventBus = eventBus;
    }

    /**
     * Base class for all state change events.
     * Provides a common type for all state events.
     */
    public static abstract class StateEvent {
        private final Object source;

        public StateEvent(Object source) {
            this.source = source;
        }

        public Object getSource() {
            return source;
        }
    }

    /**
     * Event fired when the active database changes
     */
    public static class ActiveDatabaseChangedEvent extends StateEvent {
        private final BibDatabaseContext newDatabase;

        public ActiveDatabaseChangedEvent(BibDatabaseContext newDatabase) {
            super(StateManager.class);
            this.newDatabase = newDatabase;
        }

        public BibDatabaseContext getNewDatabase() {
            return newDatabase;
        }
    }

    /**
     * Event fired when the selected entries change
     */
    public static class SelectedEntriesChangedEvent extends StateEvent {
        private final List<BibEntry> entries;

        public SelectedEntriesChangedEvent(List<BibEntry> entries) {
            super(StateManager.class);
            this.entries = new ArrayList<>(entries);
        }

        public List<BibEntry> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }

    /**
     * Event fired when the selected groups change
     */
    public static class SelectedGroupsChangedEvent extends StateEvent {
        private final BibDatabaseContext context;
        private final List<GroupTreeNode> groups;

        public SelectedGroupsChangedEvent(BibDatabaseContext context, List<GroupTreeNode> groups) {
            super(StateManager.class);
            this.context = context;
            this.groups = new ArrayList<>(groups);
        }

        public BibDatabaseContext getContext() {
            return context;
        }

        public List<GroupTreeNode> getGroups() {
            return Collections.unmodifiableList(groups);
        }
    }

    /**
     * Event fired when the search query changes
     */
    public static class SearchQueryChangedEvent extends StateEvent {
        private final SearchQuery searchQuery;
        private final SearchType searchType;

        public SearchQueryChangedEvent(SearchQuery searchQuery, SearchType searchType) {
            super(StateManager.class);
            this.searchQuery = searchQuery;
            this.searchType = searchType;
        }

        public SearchQuery getSearchQuery() {
            return searchQuery;
        }

        public SearchType getSearchType() {
            return searchType;
        }
    }

    /**
     * Event fired when the active tab changes
     */
    public static class ActiveTabChangedEvent extends StateEvent {
        private final LibraryTab newTab;

        public ActiveTabChangedEvent(LibraryTab newTab) {
            super(StateManager.class);
            this.newTab = newTab;
        }

        public LibraryTab getNewTab() {
            return newTab;
        }
    }

    /**
     * Add an observer for a specific state event type
     *
     * @param eventType The class of the event to observe
     * @param observer  The consumer to be called when the event occurs
     * @param <T>       The type of event
     */
    public <T extends StateEvent> void addObserver(Class<T> eventType, Consumer<T> observer) {
        eventBus.subscribe(eventType, observer);
    }

    /**
     * Remove an observer for a specific state event type
     *
     * @param eventType The class of the event to stop observing
     * @param observer  The consumer to be removed
     * @param <T>       The type of event
     */
    public <T extends StateEvent> void removeObserver(Class<T> eventType, Consumer<T> observer) {
        eventBus.unsubscribe(eventType, observer);
    }

    public ObservableList<SidePaneType> getVisibleSidePaneComponents() {
        return visibleSidePanes;
    }

    public CustomLocalDragboard getLocalDragboard() {
        return localDragboard;
    }

    public ObservableList<BibDatabaseContext> getOpenDatabases() {
        return openDatabases;
    }

    public OptionalObjectProperty<BibDatabaseContext> activeDatabaseProperty() {
        return activeDatabase;
    }

    public OptionalObjectProperty<LibraryTab> activeTabProperty() {
        return activeTab;
    }

    /**
     * Sets the active tab and notifies observers
     *
     * @param tab The new active tab
     */
    public void setActiveTab(LibraryTab tab) {
        activeTab.set(Optional.ofNullable(tab));
        if (tab != null) {
            eventBus.publish(new ActiveTabChangedEvent(tab));
        }
    }

    public OptionalObjectProperty<SearchQuery> activeSearchQuery(SearchType type) {
        return type == SearchType.NORMAL_SEARCH ? activeSearchQuery : activeGlobalSearchQuery;
    }

    /**
     * Sets the active search query and notifies observers
     *
     * @param query The new search query
     * @param type  The search type
     */
    public void setActiveSearchQuery(SearchQuery query, SearchType type) {
        if (type == SearchType.NORMAL_SEARCH) {
            activeSearchQuery.set(Optional.ofNullable(query));
        } else {
            activeGlobalSearchQuery.set(Optional.ofNullable(query));
        }
        eventBus.publish(new SearchQueryChangedEvent(query, type));
    }

    public StringProperty searchQueryProperty() {
        return searchQueryProperty;
    }

    public IntegerProperty searchResultSize(SearchType type) {
        return type == SearchType.NORMAL_SEARCH ? searchResultSize : globalSearchResultSize;
    }

    public ObservableList<BibEntry> getSelectedEntries() {
        return selectedEntries;
    }

    /**
     * Sets the selected entries and notifies observers
     *
     * @param newSelectedEntries The new selected entries
     */
    public void setSelectedEntries(List<BibEntry> newSelectedEntries) {
        selectedEntries.setAll(newSelectedEntries);
        eventBus.publish(new SelectedEntriesChangedEvent(newSelectedEntries));
    }

    /**
     * Sets the selected groups and notifies observers
     *
     * @param context          The database context
     * @param newSelectedGroups The new selected groups
     */
    public void setSelectedGroups(BibDatabaseContext context, List<GroupTreeNode> newSelectedGroups) {
        Objects.requireNonNull(newSelectedGroups);
        selectedGroups.computeIfAbsent(context.getUid(), k -> FXCollections.observableArrayList()).setAll(newSelectedGroups);
        eventBus.publish(new SelectedGroupsChangedEvent(context, newSelectedGroups));
    }

    public ObservableList<GroupTreeNode> getSelectedGroups(BibDatabaseContext context) {
        return selectedGroups.computeIfAbsent(context.getUid(), k -> FXCollections.observableArrayList());
    }

    /**
     * Clears the selected groups and notifies observers
     *
     * @param context The database context
     */
    public void clearSelectedGroups(BibDatabaseContext context) {
        selectedGroups.computeIfAbsent(context.getUid(), k -> FXCollections.observableArrayList()).clear();
        eventBus.publish(new SelectedGroupsChangedEvent(context, Collections.emptyList()));
    }

    public void setIndexManager(BibDatabaseContext database, IndexManager indexManager) {
        indexManagers.put(database.getUid(), indexManager);
    }

    public Optional<IndexManager> getIndexManager(BibDatabaseContext database) {
        return Optional.ofNullable(indexManagers.get(database.getUid()));
    }

    public Optional<BibDatabaseContext> getActiveDatabase() {
        return activeDatabase.get();
    }

    /**
     * Sets the active database and notifies observers
     *
     * @param database The new active database
     */
    public void setActiveDatabase(BibDatabaseContext database) {
        if (database == null) {
            LOGGER.info("No open database detected");
            activeDatabaseProperty().set(Optional.empty());
        } else {
            activeDatabaseProperty().set(Optional.of(database));
        }
        // Publish an event after changing active database
        eventBus.publish(new ActiveDatabaseChangedEvent(database));
    }

    public OptionalObjectProperty<Node> focusOwnerProperty() {
        return focusOwner;
    }

    public Optional<Node> getFocusOwner() {
        return focusOwner.get();
    }

    public ObservableList<Task<?>> getBackgroundTasks() {
        return backgroundTasks;
    }

    public ObservableList<Task<?>> getRunningBackgroundTasks() {
        return runningBackgroundTasks;
    }

    public void addBackgroundTask(BackgroundTask<?> backgroundTask, Task<?> task) {
        this.backgroundTasksPairs.addFirst(new Pair<>(backgroundTask, task));
    }

    public BooleanBinding getAnyTaskRunning() {
        return anyTaskRunning;
    }

    public EasyBinding<Boolean> getAnyTasksThatWillNotBeRecoveredRunning() {
        return anyTasksThatWillNotBeRecoveredRunning;
    }

    public EasyBinding<Double> getTasksProgress() {
        return tasksProgress;
    }

    public DialogWindowState getDialogWindowState(String className) {
        return dialogWindowStates.get(className);
    }

    public void setDialogWindowState(String className, DialogWindowState state) {
        dialogWindowStates.put(className, state);
    }

    public ObjectProperty<LastAutomaticFieldEditorEdit> lastAutomaticFieldEditorEditProperty() {
        return lastAutomaticFieldEditorEdit;
    }

    public void setLastAutomaticFieldEditorEdit(LastAutomaticFieldEditorEdit automaticFieldEditorEdit) {
        lastAutomaticFieldEditorEditProperty().set(automaticFieldEditorEdit);
    }

    public List<String> collectAllDatabasePaths() {
        List<String> list = new ArrayList<>();
        getOpenDatabases().stream()
                          .map(BibDatabaseContext::getDatabasePath)
                          .forEachOrdered(pathOptional -> pathOptional.ifPresentOrElse(
                                  path -> list.add(path.toAbsolutePath().toString()),
                                  () -> list.add("")));
        return list;
    }

    public void addSearchHistory(String search) {
        searchHistory.remove(search);
        searchHistory.add(search);
    }

    public ObservableList<String> getWholeSearchHistory() {
        return searchHistory;
    }

    public List<String> getLastSearchHistory(int size) {
        int sizeSearches = searchHistory.size();
        if (size < sizeSearches) {
            return searchHistory.subList(sizeSearches - size, sizeSearches);
        }
        return searchHistory;
    }

    public void clearSearchHistory() {
        searchHistory.clear();
    }

    public List<AiChatWindow> getAiChatWindows() {
        return aiChatWindows;
    }

    public BooleanProperty getEditorShowing() {
        return editorShowing;
    }
}
