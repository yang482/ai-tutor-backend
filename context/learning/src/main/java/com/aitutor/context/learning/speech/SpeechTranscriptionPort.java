package com.aitutor.context.learning.speech;

import com.aitutor.context.learning.session.StudentSchooling;

public interface SpeechTranscriptionPort {
    String transcribe(String filename, byte[] audio, StudentSchooling studentSchooling);
}
