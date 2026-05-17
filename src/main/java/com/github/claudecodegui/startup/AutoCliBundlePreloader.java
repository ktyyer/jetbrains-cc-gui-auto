package com.github.claudecodegui.startup;

import com.github.claudecodegui.bundle.AutoCliBundleService;
import com.github.claudecodegui.bundle.AutoCliBundleService.InstallOutcome;
import com.github.claudecodegui.settings.AutoCliBundleSettings;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Deploys the vendored auto-cli bundle into {@code ~/.claude/} on the first
 * project open after install or upgrade. Runs on a pooled thread so it never
 * blocks the EDT, and is fully idempotent via the version marker.
 *
 * <p>Mirrors the lifecycle pattern of {@link BridgePreloader}: same activity
 * extension point, same pooled-thread executor, same logger conventions.
 *
 * <p>If the user disabled auto-install in settings, this activity short-circuits.
 */
public class AutoCliBundlePreloader implements ProjectActivity {

    private static final Logger LOG = Logger.getInstance(AutoCliBundlePreloader.class);

    /**
     * Atomic guard: only one project-open across the entire application gets
     * to run the installer. Using {@link AtomicBoolean#compareAndSet(boolean, boolean)}
     * collapses the check-and-set into a single operation, so two projects opening
     * concurrently cannot both observe {@code false} and double-trigger extraction.
     */
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);

    @Nullable
    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        if (!STARTED.compareAndSet(false, true)) {
            return Unit.INSTANCE;
        }

        AutoCliBundleSettings settings = AutoCliBundleSettings.getInstance();
        if (!settings.isAutoInstallEnabled()) {
            LOG.info("[AutoCliBundle] Auto-install disabled in settings, skipping");
            return Unit.INSTANCE;
        }

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                AutoCliBundleService service = new AutoCliBundleService();
                InstallOutcome outcome = service.installIfNeeded();
                handleOutcome(project, outcome, settings);
            } catch (Throwable t) {
                LOG.warn("[AutoCliBundle] Preload failed: " + t.getMessage(), t);
            }
        });

        return Unit.INSTANCE;
    }

    private void handleOutcome(Project project, InstallOutcome outcome, AutoCliBundleSettings settings) {
        switch (outcome.state) {
            case INSTALLED:
                LOG.info("[AutoCliBundle] Installed version " + outcome.version);
                if (settings.isShowFirstRunNotification()) {
                    notify(project,
                            "auto-cli " + outcome.version + " installed",
                            outcome.extraction == null
                                    ? "Resources written to ~/.claude/"
                                    : ("Files written: " + outcome.extraction.filesWritten
                                            + (outcome.extraction.filesBackedUp > 0
                                                    ? ", backed up: " + outcome.extraction.filesBackedUp
                                                    : "")),
                            NotificationType.INFORMATION);
                    settings.setShowFirstRunNotification(false);
                }
                break;
            case UP_TO_DATE:
                LOG.debug("[AutoCliBundle] Already at version " + outcome.version);
                break;
            case SKIPPED:
                LOG.info("[AutoCliBundle] Install skipped: " + outcome.message);
                break;
            case FAILED:
                LOG.warn("[AutoCliBundle] Install failed: " + outcome.message);
                notify(project,
                        "auto-cli install failed",
                        outcome.message + " — /auto and related commands may be unavailable.",
                        NotificationType.WARNING);
                break;
        }
    }

    private void notify(Project project, String title, String content, NotificationType type) {
        try {
            NotificationGroupManager.getInstance()
                    .getNotificationGroup("CC GUI Notifications")
                    .createNotification(title, content, type)
                    .notify(project);
        } catch (Throwable t) {
            LOG.debug("[AutoCliBundle] Notification not delivered: " + t.getMessage());
        }
    }
}
