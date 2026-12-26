package com.aitutor.context.learning.session;

public record StudentSchooling(SchoolLevel schoolLevel, int grade) {
    public enum SchoolLevel { ELEMENTARY, MIDDLE, HIGH }
}
