package io.github.tiaxter.extension.hinge;

/**
 * Lambdas for the code of Hinge. The patch makes each class implement the interface that Hinge expects, which cannot
 * be named here because the extension is compiled without Hinge.
 */
final class Lambdas {

    private Lambdas() {
    }

    /** Function0: opens the history. */
    static final class OpenHistory {
        public Object invoke() {
            HistoryPatch.open();
            return null;
        }
    }

    /** Function0: downloads a photo or a video. */
    static final class DownloadMedia {
        private final String url;
        private final boolean video;
        private final String name;
        private final int number;

        DownloadMedia(String url, boolean video, String name, int number) {
            this.url = url;
            this.video = video;
            this.name = name;
            this.number = number;
        }

        public Object invoke() {
            HistoryPatch.download(url, video, name, number);
            return null;
        }
    }

    /** Function1: does nothing. */
    static final class NoAction {
        public Object invoke(Object argument) {
            return null;
        }
    }

    /** Function2, a composable. */
    static final class ProfileContent {
        private final Object profile;
        private final Object callback = new NoAction();

        ProfileContent(Object profile) {
            this.profile = profile;
        }

        public Object invoke(Object composer, Object flags) {
            HingeBridge.composeProfile(profile, callback, composer);
            return null;
        }
    }

    /** Function3, a composable. */
    static final class HistoryIcon {
        public Object invoke(Object scope, Object composer, Object flags) {
            HingeBridge.composeIcon(scope, composer, (Integer) flags);
            return null;
        }
    }

    /** Function3, a composable. */
    static final class DownloadIcon {
        public Object invoke(Object scope, Object composer, Object flags) {
            HingeBridge.composeDownloadIcon(scope, composer, (Integer) flags);
            return null;
        }
    }

    /** Function0: opens the statistics. */
    static final class OpenStats {
        public Object invoke() {
            StatsPatch.open();
            return null;
        }
    }

    /** Function3, a composable. */
    static final class StatsIcon {
        public Object invoke(Object scope, Object composer, Object flags) {
            HingeBridge.composeStatsIcon(scope, composer, (Integer) flags);
            return null;
        }
    }
}
