package com.elena.voice;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** One screen: type text, tap Speak, hear it. Everything is labelled for TalkBack. */
public class MainActivity extends Activity {

    private static final int REQ_IMPORT = 1001;

    private EditText input;
    private Button speakButton;
    private Button stopButton;
    private Button voiceButton;
    private Button helpButton;
    private TextView voiceStatus;
    private TextView progressText;
    private ProgressBar bar;

    private TtsEngine engine;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean busy;
    private boolean downloading;
    private String pendingSpeak;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        input = (EditText) findViewById(R.id.input);
        speakButton = (Button) findViewById(R.id.speak);
        stopButton = (Button) findViewById(R.id.stop);
        voiceButton = (Button) findViewById(R.id.voice_button);
        helpButton = (Button) findViewById(R.id.help_button);
        voiceStatus = (TextView) findViewById(R.id.voice_status);
        progressText = (TextView) findViewById(R.id.progress_text);
        bar = (ProgressBar) findViewById(R.id.progress_bar);

        engine = new TtsEngine();
        stopButton.setEnabled(false);
        CustomWords.ensureDefaults(getFilesDir());

        speakButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onSpeakPressed();
            }
        });
        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.stop();
                progressText.setText("Stopped.");
            }
        });
        voiceButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showVoiceMenu();
            }
        });
        helpButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHelp();
            }
        });

        refreshVoiceStatus();
        if (savedInstanceState == null && VoiceStore.current(getFilesDir()) == null) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    promptInstall();
                }
            }, 700);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshVoiceStatus();
        File voice = VoiceStore.current(getFilesDir());
        if (voice != null && !engine.isLoaded() && !busy && !downloading) {
            loadVoice(voice);
        }
    }

    @Override
    protected void onDestroy() {
        engine.release();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- voice state

    private void refreshVoiceStatus() {
        File voice = VoiceStore.current(getFilesDir());
        if (voice == null) {
            voiceStatus.setText("Voice not installed yet.");
            return;
        }
        try {
            VoiceConfig c = VoiceStore.config(voice);
            long mb = VoiceStore.sizeOf(voice) / (1024L * 1024L);
            voiceStatus.setText(String.format(Locale.US, "Voice ready: %s. %s megabytes in %s.",
                    c.displayName, mb, voice.getName()));
        } catch (Exception e) {
            voiceStatus.setText("Voice ready.");
        }
    }

    private void loadVoice(final File voice) {
        busy = true;
        progressText.setText("Loading the voice, please wait...");
        engine.loadAsync(voice, CustomWords.file(getFilesDir()), new TtsEngine.Listener() {
            @Override
            public void onReady(int sampleRate, VoiceConfig config) {
                engine.setSpeaker(config.defaultSpeaker);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        refreshVoiceStatus();
                        progressText.setText("Voice ready.");
                        if (pendingSpeak != null) {
                            String text = pendingSpeak;
                            pendingSpeak = null;
                            startSpeaking(text);
                        }
                    }
                });
            }

            @Override
            public void onSentence(int index, int total, String text) {
                final int i = index;
                final int n = total;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        bar.setVisibility(View.VISIBLE);
                        bar.setMax(n);
                        bar.setProgress(i + 1);
                        progressText.setText(String.format(Locale.US, "Reading sentence %d of %d.", i + 1, n));
                    }
                });
            }

            @Override
            public void onFinished(final boolean stopped, final int skipped) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        speakButton.setEnabled(true);
                        stopButton.setEnabled(false);
                        bar.setVisibility(View.GONE);
                        String msg = stopped ? "Stopped." : "Finished.";
                        if (skipped > 0) {
                            msg += " " + skipped + " sentence" + (skipped == 1 ? "" : "s")
                                    + " could not be read: the voice does not know some of those words.";
                        }
                        progressText.setText(msg);
                    }
                });
            }

            @Override
            public void onError(final String message) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        speakButton.setEnabled(true);
                        stopButton.setEnabled(false);
                        bar.setVisibility(View.GONE);
                        progressText.setText("Voice problem: " + message);
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- speaking

    private void onSpeakPressed() {
        if (downloading) {
            progressText.setText("Still installing the voice. Please wait.");
            return;
        }
        if (busy) {
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            progressText.setText("The text box is empty. Type or paste some text first.");
            input.requestFocus();
            return;
        }
        File voice = VoiceStore.current(getFilesDir());
        if (voice == null) {
            progressText.setText("No voice installed yet.");
            promptInstall();
            return;
        }
        if (!engine.isLoaded()) {
            pendingSpeak = text;
            loadVoice(voice);
            return;
        }
        startSpeaking(text);
    }

    private void startSpeaking(String text) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) {
            try {
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
            } catch (Throwable ignored) {
            }
        }
        busy = true;
        speakButton.setEnabled(false);
        stopButton.setEnabled(true);
        bar.setVisibility(View.VISIBLE);
        bar.setMax(1);
        bar.setProgress(0);
        progressText.setText("Starting...");
        engine.speakAsync(text, engineListener());
    }

    private TtsEngine.Listener engineListener() {
        return new TtsEngine.Listener() {
            @Override
            public void onReady(int sampleRate, VoiceConfig config) {
            }

            @Override
            public void onSentence(int index, int total, String text) {
                final int i = index;
                final int n = total;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        bar.setMax(n);
                        bar.setProgress(i + 1);
                        progressText.setText(String.format(Locale.US, "Reading sentence %d of %d.", i + 1, n));
                    }
                });
            }

            @Override
            public void onFinished(final boolean stopped, final int skipped) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        speakButton.setEnabled(true);
                        stopButton.setEnabled(false);
                        bar.setVisibility(View.GONE);
                        String msg = stopped ? "Stopped." : "Finished.";
                        if (skipped > 0) {
                            msg += " " + skipped + " sentence" + (skipped == 1 ? "" : "s")
                                    + " could not be read: the voice does not know some of those words.";
                        }
                        progressText.setText(msg);
                    }
                });
            }

            @Override
            public void onError(final String message) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        speakButton.setEnabled(true);
                        stopButton.setEnabled(false);
                        bar.setVisibility(View.GONE);
                        progressText.setText("Voice problem: " + message);
                    }
                });
            }
        };
    }

    // ---------------------------------------------------------------- install / import

    private void promptInstall() {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Elena's voice is not installed");
        b.setMessage("The voice is a one time download of about " + megabytes() + " megabytes.\n\n"
                + "Tap Install now to download it. If you already have the voice file, tap Import instead.");
        b.setPositiveButton("Install now", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                startDownload();
            }
        });
        b.setNeutralButton("Import", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                pickZip();
            }
        });
        b.setNegativeButton("Not now", null);
        b.show();
    }

    private String megabytes() {
        long bytes = VoiceInstaller.DEFAULT_BYTES;
        if (bytes <= 0) {
            return "180";
        }
        return String.valueOf(bytes / (1024L * 1024L));
    }

    private void startDownload() {
        if (downloading) {
            return;
        }
        downloading = true;
        speakButton.setEnabled(false);
        stopButton.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        bar.setMax(100);
        bar.setProgress(0);
        progressText.setText("Starting the download.");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File zip = new File(getCacheDir(), "voice-download.zip");
                try {
                    VoiceInstaller.download(VoiceInstaller.DEFAULT_URLS, zip, new VoiceInstaller.Progress() {
                        @Override
                        public void onMessage(final String message) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    progressText.setText(message);
                                }
                            });
                        }

                        @Override
                        public void onDone(File voiceDir) {
                        }

                        @Override
                        public void onError(String message) {
                        }
                    });
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            progressText.setText("Download finished. Unpacking the voice, this can take a minute.");
                            bar.setProgress(100);
                        }
                    });
                    final File dir = VoiceInstaller.installZip(zip, getFilesDir());
                    //noinspection ResultOfMethodCallIgnored
                    zip.delete();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            downloading = false;
                            speakButton.setEnabled(true);
                            bar.setVisibility(View.GONE);
                            refreshVoiceStatus();
                            progressText.setText("Voice installed. Type some text and tap Speak.");
                            loadVoice(dir);
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            downloading = false;
                            speakButton.setEnabled(true);
                            bar.setVisibility(View.GONE);
                            progressText.setText("The voice could not be installed: " + message(e)
                                    + " You can try again, or import the voice file.");
                        }
                    });
                }
            }
        }, "voice-download").start();
    }

    private void pickZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable e) {
            progressText.setText("No file picker is available on this phone.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        downloading = true;
        speakButton.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        bar.setMax(100);
        bar.setIndeterminate(true);
        progressText.setText("Importing the voice file, please wait.");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File zip = new File(getCacheDir(), "voice-import.zip");
                try {
                    copyUri(uri, zip);
                    final File dir = VoiceInstaller.installZip(zip, getFilesDir());
                    //noinspection ResultOfMethodCallIgnored
                    zip.delete();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            downloading = false;
                            speakButton.setEnabled(true);
                            bar.setVisibility(View.GONE);
                            bar.setIndeterminate(false);
                            refreshVoiceStatus();
                            progressText.setText("Voice imported.");
                            engine.release();
                            loadVoice(dir);
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            downloading = false;
                            speakButton.setEnabled(true);
                            bar.setVisibility(View.GONE);
                            bar.setIndeterminate(false);
                            progressText.setText("Import failed: " + message(e));
                        }
                    });
                }
            }
        }, "voice-import").start();
    }

    private void copyUri(Uri uri, File dest) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new Exception("the file could not be opened");
        }
        BufferedInputStream bin = new BufferedInputStream(in, 65536);
        OutputStream out = new FileOutputStream(dest);
        byte[] buf = new byte[65536];
        int r;
        while ((r = bin.read(buf)) > 0) {
            out.write(buf, 0, r);
        }
        out.close();
        bin.close();
        if (dest.length() < 4) {
            throw new Exception("that file is empty");
        }
    }

    // ---------------------------------------------------------------- menus

    private void showVoiceMenu() {
        final String[] items = {
                "Download the voice again",
                "Import a voice file",
                "Custom words, for names",
                "Voice details",
                "Delete the installed voice"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Voice settings");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    startDownload();
                } else if (which == 1) {
                    pickZip();
                } else if (which == 2) {
                    showCustomWords();
                } else if (which == 3) {
                    showVoiceDetails();
                } else {
                    confirmDelete();
                }
            }
        });
        b.show();
    }

    // ---------------------------------------------------------------- custom words

    private void showCustomWords() {
        final int n = CustomWords.count(getFilesDir());
        final String[] items = {
                "Add or change a word",
                "Edit the whole list",
                "Reset to the default names"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Custom words");
        b.setMessage(n + " word" + (n == 1 ? "" : "s") + " in the list. Elena speaks these instead of skipping them. Add a name, then write how it sounds in ordinary letters, for example yoo-SEF or eh-LEH-na. Capital letters mark the stressed part.");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    addWordDialog();
                } else if (which == 1) {
                    editWordsDialog();
                } else {
                    CustomWords.write(getFilesDir(), "");
                    CustomWords.ensureDefaults(getFilesDir());
                    reloadVoice("The word list was reset.");
                }
            }
        });
        b.show();
    }

    private void addWordDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        final EditText word = new EditText(this);
        word.setHint("Word, for example Yousef");
        word.setTextSize(18);
        word.setSingleLine(true);
        final EditText sounds = new EditText(this);
        sounds.setHint("How it sounds, for example yoo-SEF");
        sounds.setTextSize(18);
        sounds.setSingleLine(true);
        box.addView(word);
        box.addView(sounds);
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Add a word");
        b.setView(box);
        b.setPositiveButton("Save", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                String line = CustomWords.put(getFilesDir(), word.getText().toString(), sounds.getText().toString());
                if (line == null) {
                    progressText.setText("That word could not be added. Type the word and how it sounds.");
                } else {
                    reloadVoice("Added " + word.getText().toString().trim() + ". It is now " + line + ".");
                }
            }
        });
        b.setNegativeButton("Cancel", null);
        b.show();
    }

    private void editWordsDialog() {
        final EditText ed = new EditText(this);
        ed.setText(CustomWords.read(getFilesDir()));
        ed.setTextSize(17);
        ed.setMinLines(8);
        ed.setGravity(Gravity.TOP | Gravity.START);
        ScrollView sv = new ScrollView(this);
        sv.setPadding(48, 24, 48, 0);
        sv.addView(ed);
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Word list");
        b.setMessage("One word per line: the word, then the sounds, separated by spaces.");
        b.setView(sv);
        b.setPositiveButton("Save", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                CustomWords.write(getFilesDir(), ed.getText().toString());
                reloadVoice("Word list saved.");
            }
        });
        b.setNegativeButton("Cancel", null);
        b.show();
    }

    private void reloadVoice(String message) {
        progressText.setText(message);
        engine.release();
        File voice = VoiceStore.current(getFilesDir());
        if (voice != null) {
            loadVoice(voice);
        }
    }

    private void showVoiceDetails() {
        File voice = VoiceStore.current(getFilesDir());
        StringBuilder sb = new StringBuilder();
        if (voice == null) {
            sb.append("No voice is installed.\n");
        } else {
            try {
                VoiceConfig c = VoiceStore.config(voice);
                sb.append("Name: ").append(c.displayName).append('\n');
                sb.append("Engine: ").append(c.engine).append('\n');
                sb.append("Speaker: ").append(c.speakerName).append(" (number ").append(c.defaultSpeaker).append(")\n");
                sb.append("Language: ").append(c.lang).append('\n');
                sb.append("Threads: ").append(c.numThreads).append('\n');
                sb.append("Size: ").append(VoiceStore.sizeOf(voice) / (1024L * 1024L)).append(" megabytes\n");
                sb.append("Folder: ").append(voice.getAbsolutePath()).append('\n');
            } catch (Exception e) {
                sb.append("The voice folder could not be read: ").append(message(e)).append('\n');
            }
        }
        showTextDialog("Voice details", sb.toString());
    }

    private void confirmDelete() {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Delete the installed voice?");
        b.setMessage("This frees the storage the voice uses. You can download or import it again.");
        b.setPositiveButton("Delete", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                engine.release();
                File voice = VoiceStore.current(getFilesDir());
                VoiceStore.delete(voice);
                refreshVoiceStatus();
                progressText.setText("The voice was deleted.");
            }
        });
        b.setNegativeButton("Cancel", null);
        b.show();
    }

    private void showHelp() {
        StringBuilder sb = new StringBuilder();
        sb.append("How to use Elena Voice\n\n");
        sb.append("1. Type or paste your text in the text box.\n");
        sb.append("2. Tap Speak. Elena starts reading almost at once and keeps going sentence by sentence.\n");
        sb.append("3. Tap Stop at any time to stop.\n\n");
        sb.append("The voice\n\n");
        sb.append("Elena uses the Kokoro 82 million parameter voice, speaker af heart, running fully on the phone. Nothing is sent anywhere, and it works without internet once the voice is installed.\n\n");
        sb.append("Where the voice lives\n\n");
        sb.append("The voice files are not inside the app. They sit in the app's private storage, in the folder ");
        sb.append("files/voices/. That means a new voice can be dropped in later without reinstalling the app.\n\n");
        sb.append("Replacing the voice\n\n");
        sb.append("Open Voice settings, then Import a voice file. Pick a zip file that contains one folder with these files:\n");
        sb.append("tokens.txt (always required)\n");
        sb.append("model.int8.onnx or model.onnx\n");
        sb.append("voices.bin for a Kokoro voice\n");
        sb.append("lexicon-us-en.txt and the espeak-ng-data folder for Kokoro\n");
        sb.append("For a Matcha voice: model.onnx as the acoustic model, a vocoder file, tokens.txt and the lexicon.\n\n");
        sb.append("You can also add a file called voice.json to that folder to describe the voice. For example:\n");
        sb.append("{\"engine\":\"matcha\",\"acousticModel\":\"model.onnx\",\"vocoder\":\"vocoder.onnx\",\"tokens\":\"tokens.txt\",\"lexicon\":\"lexicon.txt\",\"displayName\":\"Elena Matcha\"}\n\n");
        sb.append("If voice.json is missing, the app works it out from the file names.\n\n");
        sb.append("Custom words\n\n");
        sb.append("Elena only says words that are in her dictionary. Names like Elena and Yousef are not, so the app keeps its own short list and speaks them from there. Open Voice settings, then Custom words, to add a name: type the word and then how it sounds in ordinary letters, like yoo-SEF or eh-LEH-na. Capital letters mark the stressed part. The list is a plain text file in the app's storage, and you can edit the whole thing by hand if you prefer.\n\n");
        sb.append("Known limit\n\n");
        sb.append("A word that is in neither list is skipped, and the app tells you how many sentences could not be read at all.");
        showTextDialog("Help", sb.toString());
    }

    private void showTextDialog(String title, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(17);
        tv.setPadding(48, 24, 48, 24);
        tv.setMovementMethod(new ScrollingMovementMethod());
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("Close", null)
                .show();
    }

    private static String message(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) {
            m = e.getClass().getSimpleName();
        }
        return m;
    }
}
