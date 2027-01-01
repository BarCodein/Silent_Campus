package org.quietcampus.app;

import org.quietcampus.desktop.WorkspaceCourses.Exercise;
import org.quietcampus.desktop.WorkspaceCourses.ExerciseAction;
import org.quietcampus.desktop.WorkspaceCourses.ExerciseUpdate;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The host worker publishes one immutable snapshot. UI queries never touch the workspace. */
record ExerciseHostRows(Map<RawItem, Row> rows, Optional<String> address, ExerciseUpdate update) {
    static final ExerciseHostRows EMPTY = new ExerciseHostRows(Map.of(), Optional.empty(), null);
    private static final Row ABSENT = new Row(Exercise.UNAVAILABLE, "", false, false, "", false);
    private static final Row BUSY = new Row(Exercise.RUNNING, "", false, false, "", false);

    ExerciseHostRows {
        rows = Map.copyOf(rows);
    }

    record Row(Exercise state, String receipt, boolean resumable, boolean confirmable,
               String verifiedAddress, boolean stoppedBeforeDispatch) {
        @Override public String toString() { return "Row[" + state + "]"; }
    }

    @Override public String toString() { return "ExerciseHostRows[" + rows.size() + ", " + update + "]"; }

    Row row(RawItem item) {
        return item == null ? ABSENT : rows.getOrDefault(item, ABSENT);
    }

    UUID request() {
        return update != null && update.status() == Exercise.RUNNING ? update.request() : null;
    }

    Optional<String> retakeAddress(RawItem item, Instant now) {
        var row = row(item);
        if (row.state() != Exercise.RECORDED && !(row.stoppedBeforeDispatch() && !row.confirmable()))
            return Optional.empty();
        return address.filter(a -> !a.isBlank() && a.equals(row.verifiedAddress()))
                .filter(a -> item.dueAt().filter(now::isBefore).isPresent());
    }

    Optional<String> confirmationAddress(RawItem item) {
        var row = row(item);
        return row.confirmable() && row.state() == Exercise.CHECK_PLATFORM && !row.verifiedAddress().isEmpty()
                ? Optional.of(row.verifiedAddress()) : Optional.empty();
    }

    ExerciseHostRows refresh(List<RawItem> items, PrivateWorkspace db, MoocDelegation history) {
        var next = new HashMap<RawItem, Row>();
        for (var item : items) {
            if (!MoocDelegation.paired(item)) continue;
            var current = rows.get(item);
            next.put(item, current != null ? current : restore(item, db, history));
        }
        return new ExerciseHostRows(next, SpocPairing.address(db), update);
    }

    private static Row restore(RawItem item, PrivateWorkspace db, MoocDelegation history) {
        var closed = ExerciseClosure.find(db, item);
        if (closed.isPresent()) {
            var saved = closed.get();
            return new Row(Exercise.OWNER_CONFIRMED,
                    "人工确认时平台显示有效提交 " + saved.used() + "/" + saved.total() + "。", false, false, "", false);
        }
        var status = history.previous(item).map(result -> Exercise.valueOf(result.name())).orElse(Exercise.ELIGIBLE);
        return new Row(status, hint(item, status, history), history.canResume(item), false, "",
                status == Exercise.CHECK_PLATFORM && history.stoppedBeforeDispatch(item));
    }

    private static String hint(RawItem item, Exercise state, MoocDelegation history) {
        return state == Exercise.MANUAL || state == Exercise.CHECK_PLATFORM ? history.recoveryHint(item) : "";
    }

    ExerciseHostRows running(UUID id, RawItem item, ExerciseAction action) {
        return with(BUSY, new ExerciseUpdate(id, item, action, Exercise.RUNNING, false));
    }

    private ExerciseHostRows with(Row row, ExerciseUpdate event) {
        var next = new HashMap<>(rows);
        next.put(event.item(), row);
        return new ExerciseHostRows(next, address, event);
    }

    // A failed lookup keeps the prior status, never the old permission to confirm or retake.
    ExerciseHostRows finished(Exercise prior, String list, MoocDelegation.Decision decision, MoocDelegation history) {
        var item = update.item();
        var action = update.action();
        boolean confirm = action == ExerciseAction.CONFIRM;
        boolean lookup = confirm || action == ExerciseAction.LOOKUP;
        var result = decision == null ? history.previous(item).orElse(MoocDelegation.Result.MANUAL) : decision.result();
        var status = Exercise.valueOf(result.name());
        if (confirm) {
            if (decision == null || status != Exercise.OWNER_CONFIRMED && status != Exercise.COMPLETED) status = prior;
        } else if (lookup && (decision == null || !decision.newReport() && status != Exercise.RECORDED)) {
            status = prior;
        }
        boolean observed = action == ExerciseAction.LOOKUP && decision != null;
        boolean confirmable = observed && status == Exercise.CHECK_PLATFORM && decision.observedSubmission();
        String verified = confirmable || observed && decision.retakeAvailable() ? list : "";
        String details = decision == null ? "" : decision.receipt();
        var event = new ExerciseUpdate(update.request(), item, action, status, lookup && !details.isBlank());
        if (lookup) {
            if (details.isEmpty()) details = "未能核对 SPOC 成绩，请检查列表地址和登录状态。";
        } else if (list != null && status == Exercise.MANUAL && history.unstarted(item)) {
            // Report the failure, but offer a fresh grant if preflight never entered a paper.
            if (details.isBlank()) details = "尚未进入测验，可检查登录或模型配置后重新授权。";
            status = Exercise.ELIGIBLE;
        } else {
            details += hint(item, status, history);
        }
        boolean resume = status != Exercise.RECORDED && status != Exercise.OWNER_CONFIRMED && history.canResume(item);
        return with(new Row(status, details, resume, confirmable, verified,
                status == Exercise.CHECK_PLATFORM && history.stoppedBeforeDispatch(item)), event);
    }
}
