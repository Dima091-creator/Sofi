package dev.jarvis;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class YandexMusicController {
    static final String PACKAGE = "ru.yandex.music";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> RECENT = new ArrayDeque<>();
    private static final String WAVE = "моя волна|my wave|mening to'lqinim";
    private static final String COLLECTION = "коллекция|collection|kolleksiya";
    private static final String HISTORY = "история прослушивания|история|listening history|eshitish tarixi";
    private static int revision;
    private static final String FAILED = "Яндекс Музыка не подтвердила выполнение команды.";

    private YandexMusicController() {}

    static boolean hasContext(Context context) { return player(context) != null; }

    static void cancelPending() { revision++; }

    static boolean canResume(Context context) {
        MediaController player = player(context);
        PlaybackState state = player == null ? null : player.getPlaybackState();
        return state != null && !title(player).isEmpty() &&
            (state.getState() == PlaybackState.STATE_PAUSED || state.getState() == PlaybackState.STATE_STOPPED) &&
            has(state.getActions(), PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE);
    }

    static void execute(Activity activity, SofiLanguageEngine.Command command, Consumer<String> result) {
        execute(activity.getApplicationContext(), activity, command, result);
    }

    static void execute(Context app, Activity activity, SofiLanguageEngine.Command command, Consumer<String> result) {
        int token = ++revision;
        try {
            dispatch(app, activity, command, result, token);
        } catch (RuntimeException failure) {
            android.util.Log.w("SofiYandex", "Player rejected a command", failure);
            result.accept(FAILED);
        }
    }

    private static void dispatch(Context app, Activity activity, SofiLanguageEngine.Command cmd,
                                 Consumer<String> done, int token) {
        switch (cmd.action) {
            case VOLUME_MAX: volume(app, 1, done); return;
            case NIGHT: volume(app, 0.20, done); return;
            case SEARCH:
                done.accept(search(activity, cmd.parameter) ? "Открыт поиск в Яндекс Музыке. " + cmd.parameter :
                    "Поиск Яндекс Музыки недоступен.");
                return;
            case TRACK: named(app, activity, cmd.parameter, token, done); return;
            case MOOD:
                String query = cmd.parameter.equals("спокойное") ? "спокойная музыка" :
                    (cmd.parameter.startsWith("для ") ? "музыка " : "") + cmd.parameter;
                if (search(activity, query) && YandexPlayerAccess.current() != null)
                    readResults(app, query, token, 12, true, done);
                else if (activity != null && YandexPlayerAccess.current() == null)
                    done.accept("Для автоматического запуска по настроению включи «Выбор трека в Яндекс Музыке».");
                else done.accept("Поиск вариантов в Яндекс Музыке недоступен.");
                return;
            case ALBUM: case ARTIST: case PLAYLIST: case PODCAST: case GENRE:
                namedCategory(app, activity, cmd, token, done);
                return;
            case WAVE: interfaceAction(app, activity, WAVE, token, done, true); return;
            case COLLECTION: interfaceAction(app, activity, COLLECTION, token, done, false); return;
            case HISTORY: interfaceAction(app, activity, HISTORY, token, done, false); return;
            case SLEEP_CANCEL:
                SofiMusicAlarm.cancel(app, SofiMusicAlarm.SLEEP);
                done.accept("Таймер музыки отменён.");
                return;
            case OTHER:
                if ("quieter".equals(cmd.parameter)) {
                    AudioManager audio = app.getSystemService(AudioManager.class);
                    if (audio != null) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0);
                    done.accept(audio == null ? "Громкость недоступна." : "Сделала немного тише.");
                    return;
                }
                break;
            default: break;
        }
        MediaController player = player(app);
        if (player == null) {
            if (cmd.action == SofiLanguageEngine.Action.RANDOM) {
                randomSearch(app, activity, "", token, done);
            } else if (cmd.action == SofiLanguageEngine.Action.PLAY && launch(activity)) {
                done.accept("Яндекс Музыка открыта. Для управления запусти трек и включи «Доступ к плееру» в настройках Софи.");
            } else {
                done.accept("Сессия Яндекс Музыки недоступна. Запусти трек и проверь «Доступ к плееру» в настройках Софи.");
            }
            return;
        }
        PlaybackState state = player.getPlaybackState();
        MediaController.TransportControls controls = player.getTransportControls();
        long actions = state == null ? 0 : state.getActions();
        String before = identity(player);
        switch (cmd.action) {
            case PLAY: case RESUME:
                if (playing(player)) { done.accept("Уже играет " + description(player) + "."); return; }
                if (!has(actions, PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)) break;
                controls.play();
                verify(app, token, 12, p -> playing(p) && !title(p).isEmpty() &&
                    (cmd.action != SofiLanguageEngine.Action.RESUME || before.isEmpty() || before.equals(identity(p))),
                    p -> "Играет " + description(p) + ".", done);
                return;
            case PAUSE: case STOP:
                boolean stop = cmd.action == SofiLanguageEngine.Action.STOP;
                if (state != null && (state.getState() == PlaybackState.STATE_PAUSED || state.getState() == PlaybackState.STATE_STOPPED)) {
                    done.accept("Музыка уже на паузе.");
                    return;
                }
                if (stop && has(actions, PlaybackState.ACTION_STOP)) controls.stop();
                else if (has(actions, PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)) controls.pause();
                else break;
                verify(app, token, 10, p -> {
                    PlaybackState s = p.getPlaybackState();
                    return s != null && (s.getState() == PlaybackState.STATE_PAUSED || s.getState() == PlaybackState.STATE_STOPPED);
                }, p -> "Воспроизведение остановлено.", done);
                return;
            case NEXT: case PREVIOUS: case OTHER:
                boolean next = cmd.action != SofiLanguageEngine.Action.PREVIOUS;
                if (!has(actions, next ? PlaybackState.ACTION_SKIP_TO_NEXT : PlaybackState.ACTION_SKIP_TO_PREVIOUS)) break;
                long previousPosition = position(state);
                if (next) controls.skipToNext(); else controls.skipToPrevious();
                verify(app, token, 12, p -> !identity(p).isEmpty() && (!before.equals(identity(p)) ||
                    (!next && previousPosition > 4000 && position(p.getPlaybackState()) < 2500)),
                    p -> "Выбран трек " + description(p) + ".", done);
                return;
            case RESTART: case SEEK: case SEEK_DELTA:
                if (!has(actions, PlaybackState.ACTION_SEEK_TO)) break;
                long requested = cmd.number * 1000L + (cmd.action == SofiLanguageEngine.Action.SEEK_DELTA ? position(state) : 0);
                long duration = duration(player);
                long target = Math.max(0, duration > 0 ? Math.min(requested, Math.max(0, duration - 500)) : requested);
                controls.seekTo(target);
                verify(app, token, 9, p -> before.equals(identity(p)) && Math.abs(position(p.getPlaybackState()) - target) < 2000,
                    p -> "Позиция " + time(target) + ".", done);
                return;
            case CURRENT:
                done.accept(currentTrack(player, state));
                return;
            case FAVORITE_STATUS:
                PlaybackState.CustomAction like = ratingButton(player, false);
                done.accept(like == null || !selectionExposed(like) ? "Яндекс Музыка не передала статус лайка." :
                    isSelected(like) ? "Этот трек отмечен лайком." : "На этом треке нет лайка.");
                return;
            case PLAYLIST_INFO:
                CharSequence queueTitle = player.getQueueTitle();
                done.accept(queueTitle == null || queueTitle.length() == 0 ? "Яндекс Музыка не передала название плейлиста." :
                    "Название очереди — " + queueTitle + ".");
                return;
            case REMAINING:
                long remaining = duration(player) - position(state);
                done.accept(duration(player) > 0 ? "До конца трека " + time(Math.max(0, remaining)) + "." :
                    "Плеер не передал длительность трека.");
                return;
            case QUEUE: case UP_NEXT: case RANDOM:
                queue(player, app, activity, state, cmd, token, done);
                return;
            case LIKE: case DISLIKE: case UNLIKE: case FAVORITE:
                if (reaction(app, player, cmd.action, token, done)) return;
                break;
            case REPEAT: case SHUFFLE:
                done.accept("Эта сессия Яндекс Музыки не предоставляет Софи управление " +
                    (cmd.action == SofiLanguageEngine.Action.REPEAT ? "повтором." : "перемешиванием."));
                return;
            case SLEEP:
                SofiMusicAlarm.sleep(app, cmd.number);
                done.accept("Таймер музыки установлен на " + time(cmd.number * 1000L) + ".");
                return;
            default: break;
        }
        done.accept("Эта сессия Яндекс Музыки не поддерживает такую команду.");
    }

    private static boolean reaction(Context app, MediaController player, SofiLanguageEngine.Action action,
                                    int token, Consumer<String> done) {
        boolean dislike = action == SofiLanguageEngine.Action.DISLIKE;
        boolean selected = action != SofiLanguageEngine.Action.UNLIKE;
        PlaybackState.CustomAction button = ratingButton(player, dislike);
        if (button == null || !selectionExposed(button)) return false;
        if (isSelected(button) == selected) {
            done.accept(selected ? "Отметка уже стоит." : "Лайк уже снят.");
            return true;
        }
        String before = identity(player);
        player.getTransportControls().sendCustomAction(button, null);
        verify(app, token, 9, p -> before.equals(identity(p)) && ratingButton(p, dislike) != null &&
                isSelected(ratingButton(p, dislike)) == selected,
            p -> dislike ? "Дизлайк поставлен." : selected ? "Лайк поставлен." : "Лайк снят.", done);
        return true;
    }

    private static PlaybackState.CustomAction ratingButton(MediaController player, boolean dislike) {
        PlaybackState state = player.getPlaybackState();
        if (state == null) return null;
        for (PlaybackState.CustomAction candidate : state.getCustomActions()) {
            String caption = SofiLanguageEngine.normalize(candidate.getName().toString());
            if (caption.matches(dislike ? "(не нравится|dislike)(?: .*)?" : "(нравится|like)(?: .*)?")) return candidate;
        }
        return null;
    }

    private static boolean isSelected(PlaybackState.CustomAction action) {
        String text = SofiLanguageEngine.normalize(action.getName().toString());
        return !text.matches(".*(?:не выбрано|не выбран|not selected|unselected).*") &&
            text.matches(".*(?:выбрано|выбран|selected).*");
    }

    private static boolean selectionExposed(PlaybackState.CustomAction action) {
        return SofiLanguageEngine.normalize(action.getName().toString()).matches(".*(?:выбрано|выбран|selected).*");
    }

    private static void queue(MediaController player, Context app, Activity activity, PlaybackState state,
                              SofiLanguageEngine.Command cmd, int token, Consumer<String> done) {
        List<MediaSession.QueueItem> queue = player.getQueue();
        if (queue == null || queue.isEmpty()) {
            if (cmd.action == SofiLanguageEngine.Action.RANDOM) randomSearch(app, activity, artist(player), token, done);
            else done.accept("Яндекс Музыка не передала Софи очередь воспроизведения.");
            return;
        }
        long active = state == null ? MediaSession.QueueItem.UNKNOWN_ID : state.getActiveQueueItemId();
        if (cmd.action == SofiLanguageEngine.Action.QUEUE) {
            StringBuilder list = new StringBuilder("Очередь");
            for (int i = 0; i < Math.min(queue.size(), 8); i++)
                list.append("\n").append(i + 1).append(". ").append(queue.get(i).getDescription().getTitle());
            done.accept(list.toString());
            return;
        }
        if (cmd.action == SofiLanguageEngine.Action.UP_NEXT) {
            for (int i = 0; i + 1 < queue.size(); i++) {
                if (queue.get(i).getQueueId() == active) {
                    done.accept("Дальше в очереди — " + queue.get(i + 1).getDescription().getTitle() + ".");
                    return;
                }
            }
            done.accept("Плеер не передал следующий трек.");
            return;
        }
        if (state == null || !has(state.getActions(), PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)) {
            randomSearch(app, activity, artist(player), token, done);
            return;
        }
        List<MediaSession.QueueItem> available = new ArrayList<>(queue);
        available.removeIf(item -> item.getQueueId() == active);
        List<MediaSession.QueueItem> fresh = new ArrayList<>(available);
        fresh.removeIf(item -> RECENT.contains(String.valueOf(item.getDescription().getTitle())));
        if (!fresh.isEmpty()) available = fresh;
        if (available.isEmpty()) {
            randomSearch(app, activity, artist(player), token, done);
            return;
        }
        Collections.shuffle(available);
        MediaSession.QueueItem choice = available.get(0);
        player.getTransportControls().skipToQueueItem(choice.getQueueId());
        player.getTransportControls().play();
        verify(app, token, 14, p -> playing(p) && p.getPlaybackState().getActiveQueueItemId() == choice.getQueueId(),
            p -> { remember(title(p)); return "Случайный трек — " + description(p) + "."; },
            message -> {
                if (FAILED.equals(message)) randomSearch(app, activity, artist(player), token, done);
                else done.accept(message);
            });
    }

    private static void randomSearch(Context app, Activity activity, String seed, int token, Consumer<String> done) {
        if (token != revision) return;
        if (YandexPlayerAccess.current() == null) {
            done.accept("Нет доступной очереди. Для случайного выбора из поиска включи «Выбор трека в Яндекс Музыке».");
            return;
        }
        String query = seed.isEmpty() ? "популярные песни" : seed;
        if (!search(activity, query)) { done.accept("Поиск Яндекс Музыки недоступен."); return; }
        readResults(app, query, token, 12, true, message -> {
            if (!seed.isEmpty() && message.startsWith("Недостаточно")) randomSearch(app, activity, "", token, done);
            else done.accept(message);
        });
    }

    private static String currentTrack(MediaController player, PlaybackState state) {
        if (title(player).isEmpty()) return "Название трека недоступно.";
        String status = playing(player) ? "Сейчас играет " :
            state != null && state.getState() == PlaybackState.STATE_PAUSED ? "На паузе " : "Выбран трек ";
        String album = value(player, MediaMetadata.METADATA_KEY_ALBUM);
        long length = duration(player);
        String timing = length <= 0 ? "" : state == null || state.getPosition() < 0 ? " Длительность " + time(length) + "." :
            " Позиция " + time(Math.min(length, position(state))) + " из " + time(length) + ".";
        return status + description(player) + "." + (album.isEmpty() ? "" : " Альбом «" + album + "».") + timing;
    }

    private static void named(Context app, Activity activity, String query, int token, Consumer<String> done) {
        MediaController player = player(app);
        PlaybackState state = player == null ? null : player.getPlaybackState();
        if (player != null && match(query, title(player), artist(player)) >= 95) {
            if (playing(player)) { done.accept("Уже играет " + description(player) + "."); return; }
            if (state != null && has(state.getActions(), PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)) {
                String before = identity(player);
                player.getTransportControls().play();
                verify(app, token, 12, p -> playing(p) && before.equals(identity(p)),
                    p -> "Играет " + description(p) + ".", done);
                return;
            }
        }
        // MediaSession search can start a suggestion without exposing what it picked first.
        searchAndPlay(app, activity, query, token, false, done);
    }

    private static void namedCategory(Context app, Activity activity, SofiLanguageEngine.Command command,
                                      int token, Consumer<String> done) {
        MediaController player = player(app);
        PlaybackState state = player == null ? null : player.getPlaybackState();
        if ((command.action == SofiLanguageEngine.Action.ALBUM || command.action == SofiLanguageEngine.Action.ARTIST) &&
            state != null && has(state.getActions(), PlaybackState.ACTION_PLAY_FROM_SEARCH)) {
            android.os.Bundle extra = new android.os.Bundle();
            boolean album = command.action == SofiLanguageEngine.Action.ALBUM;
            extra.putString(android.provider.MediaStore.EXTRA_MEDIA_FOCUS,
                album ? "vnd.android.cursor.item/album" : "vnd.android.cursor.item/artist");
            extra.putString(album ? "android.intent.extra.album" : "android.intent.extra.artist", command.parameter);
            player.getTransportControls().playFromSearch(command.parameter, extra);
            verify(app, token, 12, p -> playing(p) && match(command.parameter,
                    album ? value(p, MediaMetadata.METADATA_KEY_ALBUM) : artist(p), "") >= 95,
                p -> "Играет " + description(p) + ".", message -> {
                    if (FAILED.equals(message) && search(activity, command.parameter))
                        done.accept("Открыт поиск по запросу «" + command.parameter + "». Запуск " +
                            (album ? "альбома" : "исполнителя") + " не подтверждён.");
                    else done.accept(message);
                });
            return;
        }
        done.accept(search(activity, command.parameter) ? "Открыт поиск по запросу «" + command.parameter +
            "». Для этого типа результата выбери карточку в Яндекс Музыке." : "Поиск Яндекс Музыки недоступен.");
    }

    private static void searchAndPlay(Context app, Activity activity, String query, int token, boolean retried,
                                      Consumer<String> done) {
        String[] fields = artistSeparator(query);
        String searchText = retried ? (fields.length == 2 ? fields[0] : query.replaceAll("[«»\",—–]", " ").trim())
            : searchWords(query);
        if (token != revision) return;
        YandexPlayerAccess access = YandexPlayerAccess.current();
        boolean replaced = retried && access != null && access.replaceSearch(searchWords(query), searchText);
        if (!replaced && !search(activity, searchText)) { done.accept("Поиск Яндекс Музыки недоступен."); return; }
        if (access == null) {
            done.accept("Открыт поиск «" + query + "». Для автоматического выбора трека включи «Выбор трека в Яндекс Музыке» в настройках Софи.");
            return;
        }
        readResults(app, searchText, query, token, 13, message -> {
            if (!retried && message.startsWith("Не нашла") && (fields.length == 2 || query.matches(".*[«»\",—–].*"))) {
                searchAndPlay(app, activity, query, token, true, done);
                return;
            }
            done.accept(message);
        });
    }

    private static void readResults(Context app, String query, int token, int tries, boolean random, Consumer<String> done) {
        readResults(app, query, random ? "" : query, token, tries, done);
    }

    private static void readResults(Context app, String visibleQuery, String trackQuery, int token, int tries, Consumer<String> done) {
        if (token != revision) return;
        boolean random = trackQuery.isEmpty();
        YandexPlayerAccess access = YandexPlayerAccess.current();
        List<YandexPlayerAccess.Candidate> candidates = access == null ? Collections.emptyList() :
            access.tracks(visibleQuery, trackQuery);
        if (!random && artistSeparator(trackQuery).length == 2)
            candidates.removeIf(candidate -> candidate.score < 95);
        if (random && !candidates.isEmpty()) {
            MediaController playingNow = player(app);
            if (playingNow != null) candidates.removeIf(candidate -> matchesCandidate(playingNow, candidate));
        }
        if ((candidates.isEmpty() || (random && candidates.size() < 2)) && tries > 0) {
            if (!random && access != null && tries == 10) access.selectTracks(visibleQuery);
            MAIN.postDelayed(() -> readResults(app, visibleQuery, trackQuery, token, tries - 1, done), 400);
            return;
        }
        if (candidates.isEmpty() || (random && candidates.size() < 2)) {
            done.accept(random ? "Недостаточно доступных треков для случайного выбора." :
                "Не нашла подходящий трек по запросу «" + trackQuery + "».");
            return;
        }
        if (random) {
            List<YandexPlayerAccess.Candidate> fresh = new ArrayList<>(candidates);
            fresh.removeIf(candidate -> RECENT.contains(candidate.title));
            if (!fresh.isEmpty()) candidates = fresh;
            Collections.shuffle(candidates);
        } else {
            candidates.sort(Comparator.comparingInt((YandexPlayerAccess.Candidate c) -> c.score).reversed());
            YandexPlayerAccess.Candidate first = candidates.get(0);
            if (first.score < 95 || (candidates.size() > 1 && first.score - candidates.get(1).score < 12)) {
                StringBuilder choices = new StringBuilder("Какой трек включить?");
                for (int i = 0; i < Math.min(candidates.size(), 3); i++) choices.append("\n• ").append(candidates.get(i).label());
                choices.append("\nНазови песню и исполнителя.");
                done.accept(choices.toString());
                return;
            }
        }
        YandexPlayerAccess.Candidate chosen = candidates.get(0);
        if (!chosen.play()) { done.accept(FAILED); return; }
        verify(app, token, 16, p -> playing(p) && matchesCandidate(p, chosen),
            p -> { remember(chosen.title); return (random ? "Случайный трек — " : "Играет ") + description(p) + "."; }, done);
    }

    private static boolean matchesCandidate(MediaController player, YandexPlayerAccess.Candidate candidate) {
        return SofiLanguageEngine.normalize(title(player)).equals(SofiLanguageEngine.normalize(candidate.title)) &&
            (candidate.artist.isEmpty() || SofiLanguageEngine.normalize(artist(player))
                .equals(SofiLanguageEngine.normalize(candidate.artist)));
    }

    static int match(String query, String title, String artist) {
        String q = SofiLanguageEngine.normalize(query);
        String t = SofiLanguageEngine.normalize(title);
        String a = SofiLanguageEngine.normalize(artist);
        if (t.isEmpty()) return 0;
        if (q.isEmpty()) return 100;
        Set<String> queryWords = words(q);
        Set<String> trackWords = words(t + " " + a);
        if (q.equals(t + " " + a) || q.equals(a + " " + t)) return 125;
        if (!a.isEmpty() && q.contains(t) && trackWords.equals(queryWords)) return 120;
        if (q.equals(t)) return 105;
        if (trackWords.containsAll(queryWords) && q.contains(t) && !q.equals(t)) return 98;
        if (q.startsWith(t + " ") || q.endsWith(" " + t)) return 68;
        if (q.length() >= 8 && SofiLanguageEngine.distance(q, t) <= 2) return 65;
        return 0;
    }

    private static Set<String> words(String value) {
        Set<String> words = new HashSet<>(Arrays.asList(value.split(" +")));
        words.remove("");
        words.removeAll(Arrays.asList("by", "от", "исполнитель"));
        return words;
    }

    private static void remember(String title) {
        RECENT.remove(title);
        RECENT.addLast(title);
        while (RECENT.size() > 12) RECENT.removeFirst();
    }

    private static void interfaceAction(Context app, Activity activity, String label, int token,
                                        Consumer<String> done, boolean playback) {
        if (YandexPlayerAccess.current() == null) {
            done.accept("Для этой команды включи «Выбор трека в Яндекс Музыке» в настройках Софи.");
            return;
        }
        if (!launch(activity)) { done.accept("Яндекс Музыка недоступна."); return; }
        findControl(app, label, token, 12, done, playback);
    }

    private static void findControl(Context app, String label, int token, int tries, Consumer<String> done, boolean playback) {
        if (token != revision) return;
        YandexPlayerAccess access = YandexPlayerAccess.current();
        String before = player(app) == null ? "" : identity(player(app));
        if (access != null && access.click(label)) {
            if (playback) verify(app, token, 15, p -> playing(p) && !identity(p).equals(before),
                p -> "Играет " + description(p) + ".", done);
            else done.accept("Открыт раздел Яндекс Музыки.");
        } else if (tries > 0) MAIN.postDelayed(() -> findControl(app, label, token, tries - 1, done, playback), 400);
        else done.accept("Элемент недоступен на текущем экране Яндекс Музыки.");
    }

    private static void verify(Context app, int token, int tries, Predicate<MediaController> confirmed,
                               java.util.function.Function<MediaController, String> success, Consumer<String> result) {
        if (token != revision) return;
        try {
            MediaController player = player(app);
            if (player != null && confirmed.test(player)) { result.accept(success.apply(player)); return; }
            if (tries <= 0) { result.accept(FAILED); return; }
            MAIN.postDelayed(() -> verify(app, token, tries - 1, confirmed, success, result), 350);
        } catch (RuntimeException failure) {
            result.accept(FAILED);
        }
    }

    static MediaController player(Context context) {
        MediaSessionManager manager = context.getSystemService(MediaSessionManager.class);
        if (manager == null) return null;
        try {
            for (MediaController controller : manager.getActiveSessions(new ComponentName(context, "dev.jarvis.MusicAccess"))) {
                if (PACKAGE.equals(controller.getPackageName())) return controller;
            }
        } catch (SecurityException unavailable) {
            return null;
        }
        return null;
    }

    private static boolean search(Activity activity, String query) {
        Uri url = Uri.parse("https://music.yandex.ru/search").buildUpon().appendQueryParameter("text", query).build();
        return start(activity, new Intent(Intent.ACTION_VIEW, url).setPackage(PACKAGE));
    }

    private static String[] artistSeparator(String query) {
        return query.split("(?iu) +(?:от|by) +(?=\\S)", 2);
    }

    static String searchWords(String query) { return String.join(" ", artistSeparator(query)); }

    private static boolean launch(Activity activity) {
        return activity != null && start(activity, activity.getPackageManager().getLaunchIntentForPackage(PACKAGE));
    }

    private static boolean start(Activity activity, Intent intent) {
        if (activity == null || activity.isDestroyed() || intent == null) return false;
        try { activity.startActivity(intent); return true; }
        catch (RuntimeException unavailable) { return false; }
    }

    private static boolean has(long actions, long flag) { return (actions & flag) != 0; }
    static void pauseForTimer(Context app) {
        MediaController player = player(app);
        PlaybackState state = player == null ? null : player.getPlaybackState();
        if (state == null || !has(state.getActions(), PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)) return;
        if (state.getState() != PlaybackState.STATE_PAUSED && state.getState() != PlaybackState.STATE_STOPPED)
            player.getTransportControls().pause();
    }

    private static boolean playing(MediaController player) {
        PlaybackState state = player.getPlaybackState();
        return state != null && state.getState() == PlaybackState.STATE_PLAYING;
    }
    private static String value(MediaController player, String key) {
        MediaMetadata metadata = player.getMetadata();
        String value = metadata == null ? null : metadata.getString(key);
        return value == null ? "" : value;
    }
    private static String title(MediaController p) { return value(p, MediaMetadata.METADATA_KEY_TITLE); }
    private static String artist(MediaController p) { return value(p, MediaMetadata.METADATA_KEY_ARTIST); }
    private static String description(MediaController p) { return artist(p).isEmpty() ? title(p) : title(p) + " — " + artist(p); }
    private static String identity(MediaController p) {
        if (title(p).isEmpty()) return "";
        return description(p) + "\n" + value(p, MediaMetadata.METADATA_KEY_MEDIA_ID);
    }
    static long duration(MediaController player) {
        MediaMetadata metadata = player.getMetadata();
        return metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }
    static long position(PlaybackState state) {
        if (state == null) return 0;
        if (state.getPosition() < 0) return 0;
        long updated = state.getLastPositionUpdateTime();
        long elapsed = state.getState() == PlaybackState.STATE_PLAYING && updated > 0
            ? Math.max(0, SystemClock.elapsedRealtime() - updated) : 0;
        return Math.max(0, state.getPosition() + (long)(elapsed * state.getPlaybackSpeed()));
    }
    private static String time(long ms) {
        return String.format(java.util.Locale.ROOT, "%d:%02d", ms / 60000, ms / 1000 % 60);
    }
    private static void volume(Context app, double fraction, Consumer<String> done) {
        AudioManager audio = app.getSystemService(AudioManager.class);
        if (audio == null || audio.isVolumeFixed()) { done.accept("На устройстве нельзя менять громкость."); return; }
        int target = (int)Math.round(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * fraction);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
        done.accept(audio.getStreamVolume(AudioManager.STREAM_MUSIC) == target ?
            "Громкость мультимедиа " + Math.round(fraction * 100) + "%." : "Устройство не подтвердило громкость.");
    }
}
