package com.example.easytap.data.model;

/** 进程内播放状态（不做持久化），经 SchemeExecutor.state() 以 LiveData 暴露。 */
public final class RunnerState {
    public final boolean running;
    public final long runningSchemeId;
    public final int currentRound;
    public final int currentEventIndex;
    public final int totalEvents;
    public final String hint;

    private RunnerState(boolean running, long schemeId, int round, int eventIndex,
                        int totalEvents, String hint) {
        this.running = running;
        this.runningSchemeId = schemeId;
        this.currentRound = round;
        this.currentEventIndex = eventIndex;
        this.totalEvents = totalEvents;
        this.hint = hint == null ? "" : hint;
    }

    public static RunnerState idle() {
        return new RunnerState(false, 0, 0, -1, 0, "");
    }

    public static RunnerState running(long schemeId, int round, int eventIndex,
                                      int totalEvents, String hint) {
        return new RunnerState(true, schemeId, round, eventIndex, totalEvents, hint);
    }

    public RunnerState withRound(int round, String hint) {
        return new RunnerState(running, runningSchemeId, round, currentEventIndex, totalEvents, hint);
    }

    public RunnerState withEventIndex(int index, String hint) {
        return new RunnerState(running, runningSchemeId, currentRound, index, totalEvents, hint);
    }

    public RunnerState withHint(String hint) {
        return new RunnerState(running, runningSchemeId, currentRound, currentEventIndex, totalEvents, hint);
    }

    public static RunnerState stopped(String hint) {
        return new RunnerState(false, 0, 0, -1, 0, hint);
    }
}
