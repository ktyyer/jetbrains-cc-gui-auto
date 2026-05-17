package com.github.claudecodegui.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Persistent application-level settings for the offline auto-cli bundle
 * deployer. Controls whether the plugin auto-installs the bundled
 * {@code auto-cli.zip} into {@code ~/.claude/} on first launch, and whether to
 * surface a one-shot first-run notification.
 */
@State(
        name = "ClaudeCodeAutoCliBundleSettings",
        storages = @Storage("claudeCodeAutoCliBundle.xml")
)
@Service(Service.Level.APP)
public final class AutoCliBundleSettings implements PersistentStateComponent<AutoCliBundleSettings.State> {

    private State myState = new State();

    public static AutoCliBundleSettings getInstance() {
        return ApplicationManager.getApplication().getService(AutoCliBundleSettings.class);
    }

    @Override
    public @Nullable State getState() {
        return myState;
    }

    @Override
    public void loadState(@NotNull State state) {
        myState = state;
    }

    public boolean isAutoInstallEnabled() {
        return myState.autoInstallEnabled;
    }

    public void setAutoInstallEnabled(boolean enabled) {
        myState.autoInstallEnabled = enabled;
    }

    public boolean isShowFirstRunNotification() {
        return myState.showFirstRunNotification;
    }

    public void setShowFirstRunNotification(boolean show) {
        myState.showFirstRunNotification = show;
    }

    public String getConflictPolicy() {
        return myState.conflictPolicy;
    }

    public void setConflictPolicy(String policy) {
        myState.conflictPolicy = policy;
    }

    public static class State {
        // Default ON: install-immediately is the headline UX for offline users.
        public boolean autoInstallEnabled = true;
        // One-shot: turned off after the first successful install completes.
        public boolean showFirstRunNotification = true;
        // BACKUP | SKIP | OVERWRITE — matches AutoCliInstallPolicy values.
        public String conflictPolicy = "BACKUP";
    }
}
