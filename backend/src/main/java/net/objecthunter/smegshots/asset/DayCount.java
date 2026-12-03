package net.objecthunter.smegshots.asset;

import java.time.LocalDate;

/** A local capture day and how many assets it has. */
public record DayCount(LocalDate day, long count) {
}
