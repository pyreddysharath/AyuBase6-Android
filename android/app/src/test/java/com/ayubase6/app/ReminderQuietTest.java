package com.ayubase6.app;

import static org.junit.Assert.assertEquals;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Quiet time: no Health Break inside the hours; each break starts again when they end, plus its own few minutes. */
public class ReminderQuietTest {
    private static List<Integer> minutes(String rule, String quiet, String exercise) throws Exception {
        JSONObject rules = new JSONObject("{\"reminders\":[" + rule + "]," + (quiet == null ? "" : "\"quiet\":" + quiet + ",") + (exercise == null ? "" : "\"exercise\":" + exercise + ",") + "\"v\":1}");
        List<Integer> out = new ArrayList<>();
        for (int m = 0; m < 1440; m++)
            if (!ReminderRules.due(rules, new ReminderRules.Local("2026-11-03", m, 2), 0).isEmpty()) out.add(m);
        return out;
    }

    private static final String LUNCH = "[{\"from\":780,\"to\":870}]";   // 1:00 PM to 2:30 PM

    private static String rule(String key, int every, int from, int off) {
        return "{\"key\":\"" + key + "\",\"title\":\"t\",\"body\":\"b\",\"every\":" + every + ",\"from\":" + from + ",\"to\":1080,\"q\":1,\"off\":" + off + "}";
    }

    @Test
    public void eyesStartAgainAtTheEndOfTheQuietTime() throws Exception {
        List<Integer> want = new ArrayList<>();
        for (int m = 600; m < 780; m += 20) want.add(m);      // 10:00 ... 12:40
        for (int m = 870; m <= 1080; m += 20) want.add(m);    // 2:30, 2:50 ... 5:50
        assertEquals(want, minutes(rule("break", 20, 600, 0), LUNCH, null));
    }

    @Test
    public void walkStartsFiveMinutesAfter() throws Exception {
        List<Integer> want = new ArrayList<>();
        for (int m = 605; m < 780; m += 45) want.add(m);      // 10:05 ... 12:50 (1:35 would be inside)
        for (int m = 875; m <= 1080; m += 45) want.add(m);    // 2:35, 3:20 ...
        assertEquals(want, minutes(rule("walk", 45, 605, 5), LUNCH, null));
    }

    @Test
    public void severalQuietTimes() throws Exception {
        String q = "[{\"from\":780,\"to\":870},{\"from\":960,\"to\":990}]";   // 1:00-2:30 and 4:00-4:30
        List<Integer> want = new ArrayList<>();
        for (int m = 600; m < 780; m += 60) want.add(m);      // 10:00, 11:00, 12:00
        for (int m = 870; m < 960; m += 60) want.add(m);      // 2:30, 3:30
        want.add(990);                                        // 4:30, again from the end of the second one
        want.add(1050);                                       // 5:30
        assertEquals(want, minutes(rule("drink", 60, 600, 0), q, null));
    }

    @Test
    public void noQuietTimeChangesNothing() throws Exception {
        List<Integer> want = new ArrayList<>();
        for (int m = 600; m <= 1080; m += 90) want.add(m);
        assertEquals(want, minutes("{\"key\":\"posture\",\"title\":\"t\",\"body\":\"b\",\"every\":90,\"from\":600,\"to\":1080}", null, null));
    }

    @Test
    public void personalRemindersAreNotSilenced() throws Exception {
        List<Integer> got = minutes("{\"key\":\"cbabc\",\"title\":\"t\",\"body\":\"b\",\"every\":60,\"from\":600,\"to\":1080}", LUNCH, null);
        assertEquals(true, got.contains(780));
    }

    @Test
    public void eyeExerciseInsideQuietTimeIsSkipped() throws Exception {
        String ex = "{\"title\":\"e\",\"body\":\"b\",\"times\":[690,800,930],\"weekdays\":[0,1,2,3,4,5,6]}";
        List<Integer> got = minutes("{\"key\":\"zzz\",\"title\":\"t\",\"body\":\"b\",\"every\":0,\"from\":0,\"to\":0}", LUNCH, ex);
        List<Integer> want = new ArrayList<>();
        want.add(690); want.add(930);                         // 800 (1:20 PM) is inside the quiet time
        assertEquals(want, got);
    }
}
