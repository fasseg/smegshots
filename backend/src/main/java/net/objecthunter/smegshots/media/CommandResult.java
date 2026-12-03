package net.objecthunter.smegshots.media;

public record CommandResult(int exitCode, String output) {

    public boolean success() {
        return exitCode == 0;
    }
}
