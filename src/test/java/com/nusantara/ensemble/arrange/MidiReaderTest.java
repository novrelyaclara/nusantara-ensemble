package com.nusantara.ensemble.arrange;

import org.junit.jupiter.api.Test;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Files are written by the JDK's own MIDI library, so the reader isn't checked against itself. */
class MidiReaderTest {
    static byte[] file(int type) throws Exception {
        Sequence sequence = new Sequence(Sequence.PPQ, 480);
        var track = sequence.createTrack();
        track.add(new MidiEvent(new MetaMessage(0x03, "Lead".getBytes(), 4), 0));
        track.add(new MidiEvent(new MetaMessage(0x51, new byte[]{0x09, 0x27, (byte) 0xC0}, 3), 0)); // 100 bpm
        track.add(new MidiEvent(new MetaMessage(0x58, new byte[]{6, 3, 24, 8}, 4), 0)); // 6/8
        int[] pitches = {60, 62, 64, 60};
        for (int i = 0; i < pitches.length; i++) {
            track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, pitches[i], 90), i * 240L));
            track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, pitches[i], 0), (i + 1) * 240L));
        }
        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 9, 36, 90), 0)); // a drum
        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 9, 36, 0), 100));
        if (type == 1) {
            var bass = sequence.createTrack();
            bass.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 1, 43, 90), 0));
            bass.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 1, 43, 0), 960));
        }
        var out = new ByteArrayOutputStream();
        MidiSystem.write(sequence, type, out);
        return out.toByteArray();
    }

    @Test
    void readsNotesTempoAndMetre() throws Exception {
        var piece = MidiReader.read(file(1));
        assertThat(piece.bpm()).isEqualTo(100);
        assertThat(piece.beatsPerBar()).isEqualTo(3);
        assertThat(piece.tracks()).extracting(MidiReader.Track::name).containsExactly("Lead", "Part 2");
        assertThat(piece.tracks().getFirst().notes()).containsExactly(new Note(0, 0.5, 60), new Note(0.5, 0.5, 62), new Note(1, 0.5, 64), new Note(1.5, 0.5, 60));
        assertThat(piece.tracks().get(1).notes()).containsExactly(new Note(0, 2, 43));
        assertThat(MidiReader.read(file(0)).tracks()).hasSize(1);
    }

    @Test
    void damagedFilesNeverDoWorseThanAClearError() throws Exception {
        byte[] good = file(1);
        Random random = new Random(1);
        for (int run = 0; run < 20_000; run++) {
            byte[] bad = random.nextBoolean() ? Arrays.copyOf(good, random.nextInt(good.length)) : good.clone();
            for (int i = 0; i < random.nextInt(6) && bad.length > 0; i++) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt(256);
            }
            try {
                MidiReader.read(bad);
            } catch (IllegalArgumentException expected) {
                assertThat(expected).hasMessageNotContaining("null");
            }
        }
    }

    @Test
    void otherFilesAreRefused() {
        assertThatThrownBy(() -> MidiReader.read("<html>".getBytes())).hasMessageContaining("isn't a MIDI file");
        assertThatThrownBy(() -> MidiReader.read(new byte[MidiReader.MAX_BYTES + 1])).hasMessageContaining("too large");
    }
}
