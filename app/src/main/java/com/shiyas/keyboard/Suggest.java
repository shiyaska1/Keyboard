package com.shiyas.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Word suggestions: a built-in list of common words plus the words (and word pairs) the user types.
 *  Everything stays on the phone, in the same "kb" preferences the backup covers. */
public class Suggest {
    private static final String KEY = "learnedWords";      // "word<TAB>count" or "word next<TAB>count" lines
    private static final int MAX = 3000;

    private static final String[] BASE = ("the to and a of in is you that it for on was with have be this are not but at we "
            + "he she they my your me so what if can all just will do no one from there or an as about up out like get when "
            + "know how go good time now see come here think want did more our some been has had would could should who "
            + "his her him them their then than too very yes ok okay please thanks thank sorry hello hi dear sir madam brother "
            + "sister friend today tomorrow yesterday morning afternoon evening night day days week month year hour minute "
            + "call called calling message send sent sending receive received reply check checked checking confirm confirmed "
            + "make made making take taken took give given gave need needed work working worked office home house shop store "
            + "price prices rate cost amount total payment pay paid cash bank account transfer balance invoice bill quotation "
            + "order orders delivery deliver delivered customer customers company product products item items stock quantity "
            + "number phone mobile address location name email whatsapp photo picture video file document details detail "
            + "information open close closed start started stop finish finished complete completed ready wait waiting later "
            + "soon before after again still already also always never sometimes maybe really much many more most less little "
            + "big small new old first last next same other another every each any anything something nothing everything "
            + "someone anyone everyone where why which because while until since between under over into through without "
            + "with within against around during only even back down off away right left wrong correct true false better best "
            + "bad great nice fine happy sad tired busy free possible impossible important easy difficult hard problem problems "
            + "issue issues solve solved solution fix fixed help helped update updated change changed add added remove removed "
            + "delete save saved download upload install uninstall button screen page app software system computer keyboard "
            + "website internet network password user login option options select type write writing read reading show showing "
            + "display print list table form text word words letter language english malayalam arabic hindi feature test testing "
            + "tested error code project design image camera record recording voice audio song sound count counting report "
            + "i'm i'll i've i'd don't didn't doesn't can't couldn't won't wouldn't isn't wasn't aren't it's that's what's there's "
            + "let's you're we're they're he's she's you'll we'll haven't hasn't shouldn't am were being does done doing going "
            + "gone went coming came getting got looking look looks find found leave left keep kept put tell told say said says "
            + "speak speaking talk talking ask asked asking answer question questions understand understood remember forget "
            + "forgot learn learning study school college class student teacher book exam lesson hospital doctor medicine health "
            + "fever pain water food tea coffee rice bread chicken fish meat egg milk sugar salt fruit breakfast lunch dinner eat "
            + "eating drink cook cooking sleep sleeping wake walk run drive driving car bus train taxi flight ticket airport visa "
            + "passport travel trip road city town village country place room door window key light power water electricity "
            + "family father mother son daughter wife husband child children baby parents uncle aunt man woman men women people "
            + "person boy girl guys team manager staff worker boss owner partner money salary rent loan buy buying bought sell "
            + "selling sold offer discount cheap expensive market business meeting plan planning schedule appointment date "
            + "monday tuesday wednesday thursday friday saturday sunday january february march april may june july august "
            + "september october november december two three four five six seven eight nine ten hundred thousand half full empty "
            + "long short high low fast slow early late near far inside outside top bottom front side middle center hot cold warm "
            + "cool dry wet clean dirty heavy white black red blue green yellow color size weight length width height box bag "
            + "paper pen table chair bed clothes shirt shoes gold silver glass metal wood plastic machine tool tools material "
            + "materials service repair maintenance install installation spare parts part piece pieces unit units model brand "
            + "quality warranty guarantee supplier supply import export shipping cargo container warehouse driver vehicle truck "
            + "contract agreement sign signature stamp license government police court law rule rules permission allow allowed "
            + "accept accepted reject rejected cancel cancelled approve approved request requested require required submit "
            + "submitted attach attached attachment forward forwarded share shared copy paste link group status online offline "
            + "believe hope wish love like liked hate feel feeling care worry worried afraid angry surprise beautiful pretty "
            + "wonderful amazing perfect excellent congratulations welcome birthday wedding party celebrate gift prayer pray god "
            + "allah inshallah alhamdulillah mashallah assalamu alaikum eid ramadan mosque church temple peace world life live "
            + "living dead death born age young together alone both few several enough almost actually probably definitely "
            + "exactly especially usually often quickly slowly easily finally suddenly however although though therefore instead "
            + "else either neither whether according regarding kindly urgent urgently immediately available availability "
            + "different difference special simple general public private personal local international national main extra "
            + "additional include included including example reason idea opinion decision choice chance result effect cause "
            + "situation condition experience knowledge ability skill job jobs interview apply application candidate position "
            + "news story history future past present moment second seconds minutes hours weeks months years times once twice "
            + "enjoy play playing game watch watching listen hear heard music movie channel subscribe follow join visit meet met "
            + "bring brought carry move moved turn turned set setting settings use used using useful try tried trying seem seems "
            + "become happen happened happening continue stay stand sit fall lost lose win won choose chosen build building "
            + "create created break broken cut draw drawing paint insert marked mark hold touch press click tap enter exit return "
            + "returned exchange refund receipt tax percent profit loss income expense expenses budget credit debit card cheque "
            + "njan enikku ente ninte ningal avan aval avar ithu athu ivide avide evide entha enthanu engane eppol ippol innu "
            + "nale innale sheri illa undu venam venda cheyyuka cheythu parayu paranju nokku vannu poyi varum pokum kitti sugham "
            + "nannayi chetta chechi mone mole amma achan umma uppa ikka").split(" ");

    private static final Map<String, Integer> rank = new HashMap<>();      // built-in word -> 1..n, higher = commoner
    static {
        for (int i = 0; i < BASE.length; i++) if (!rank.containsKey(BASE[i])) rank.put(BASE[i], BASE.length - i);
    }

    private final Context ctx;
    private final Map<String, Integer> learned = new HashMap<>();
    private String stored = "";
    private boolean dirty;

    Suggest(Context c) { ctx = c; }

    private SharedPreferences prefs() { return ctx.getSharedPreferences("kb", Context.MODE_PRIVATE); }

    /** Reads the learned words; does nothing when they have not changed (e.g. through Restore). */
    void load() {
        String s = prefs().getString(KEY, "");
        if (dirty || s.equals(stored)) return;
        stored = s;
        learned.clear();
        for (String line : s.split("\n")) {
            int t = line.indexOf('\t');
            if (t <= 0) continue;
            try { learned.put(line.substring(0, t), Integer.parseInt(line.substring(t + 1).trim())); } catch (NumberFormatException ignored) { }
        }
    }

    void save() {
        if (!dirty) return;
        dirty = false;
        List<Map.Entry<String, Integer>> all = new ArrayList<>(learned.entrySet());
        Collections.sort(all, (a, b) -> b.getValue() - a.getValue());
        if (all.size() > MAX) {
            all = new ArrayList<>(all.subList(0, MAX * 3 / 4));          // forget the rarest, make room for new ones
            learned.clear();
            for (Map.Entry<String, Integer> e : all) learned.put(e.getKey(), e.getValue());
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : all) sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        stored = sb.toString();
        prefs().edit().putString(KEY, stored).apply();
    }

    static boolean wordChar(char c) {
        int t = Character.getType(c);
        return Character.isLetter(c) || c == '\'' || c == '\u200d' || c == '\u200c'
                || t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK;
    }

    /** {previous word, word being typed} at the end of the text, either may be empty. */
    static String[] tail(CharSequence text) {
        int e = text.length(), s = e;
        while (s > 0 && wordChar(text.charAt(s - 1))) s--;
        int pe = s;
        while (pe > 0 && text.charAt(pe - 1) == ' ') pe--;
        int ps = pe;
        while (ps > 0 && wordChar(text.charAt(ps - 1))) ps--;
        return new String[]{text.subSequence(ps, pe).toString().toLowerCase(), text.subSequence(s, e).toString()};
    }

    void learn(String prev, String word) {
        String w = word.toLowerCase();
        if (w.length() < 2 && !rank.containsKey(w) || w.length() > 30 || w.startsWith("'")) return;
        bump(w);
        if (!prev.isEmpty() && prev.length() <= 30) bump(prev + " " + w);
        dirty = true;
    }

    private void bump(String k) {
        Integer n = learned.get(k);
        learned.put(k, n == null ? 1 : Math.min(9999, n + 1));
    }

    void forget(String word) {
        String w = word.toLowerCase();
        for (String k : new ArrayList<>(learned.keySet()))
            if (k.equals(w) || k.startsWith(w + " ") || k.endsWith(" " + w)) learned.remove(k);
        dirty = true;
        save();
    }

    /** Up to MAX_SHOWN words, best first. */
    private static final int MAX_SHOWN = 15;

    List<String> get(String prev, String typed) {
        final String p = typed.toLowerCase();
        final Map<String, Integer> score = new HashMap<>();
        Set<String> words = new HashSet<>(rank.keySet());
        for (Map.Entry<String, Integer> e : learned.entrySet()) {
            String k = e.getKey();
            int sp = k.indexOf(' ');
            // an unknown word has to be typed twice before it is offered, so one-off typos stay out
            if (sp < 0) { if (e.getValue() >= 2) words.add(k); }
            else if (!prev.isEmpty() && k.startsWith(prev + " ")) {
                String w = k.substring(sp + 1);
                if (w.startsWith(p) && !w.equals(p)) score.put(w, 5000 + e.getValue() * 100);
            }
        }
        if (!p.isEmpty()) {
            for (String w : words) if (w.length() > p.length() && w.startsWith(p)) add(score, w, 0);
            if (score.size() < 3 && p.length() >= 3 && !words.contains(p))
                for (String w : words) if (oneEdit(p, w)) add(score, w, -20000);     // spelling fixes go last
        } else if (score.size() < MAX_SHOWN) {
            for (String w : words) if (rank.containsKey(w) || learned.containsKey(w)) add(score, w, -20000);
        }
        List<String> out = new ArrayList<>(score.keySet());
        Collections.sort(out, (a, b) -> score.get(b) - score.get(a));
        if (out.size() > MAX_SHOWN) out = new ArrayList<>(out.subList(0, MAX_SHOWN));
        if (!typed.isEmpty() && Character.isUpperCase(typed.charAt(0))) {
            boolean all = typed.length() > 1 && typed.equals(typed.toUpperCase());
            for (int i = 0; i < out.size(); i++) {
                String w = out.get(i);
                out.set(i, all ? w.toUpperCase() : Character.toUpperCase(w.charAt(0)) + w.substring(1));
            }
        }
        return out;
    }

    private void add(Map<String, Integer> score, String w, int extra) {
        Integer had = score.get(w), r = rank.get(w), n = learned.get(w);
        int s = (r == null ? 0 : r) + (n == null ? 0 : Math.min(n, 100) * 150) + extra;
        if (had == null) score.put(w, s);
        else if (extra == 0) score.put(w, had + s);
    }

    /** One letter wrong, missing, extra, or two neighbours swapped. */
    private static boolean oneEdit(String a, String b) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > 1 || a.equals(b)) return false;
        int i = 0;
        while (i < la && i < lb && a.charAt(i) == b.charAt(i)) i++;
        if (la == lb) {
            if (a.substring(i + 1).equals(b.substring(i + 1))) return true;
            return i + 1 < la && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)
                    && a.substring(i + 2).equals(b.substring(i + 2));
        }
        return la < lb ? a.substring(i).equals(b.substring(i + 1)) : a.substring(i + 1).equals(b.substring(i));
    }
}
