package net.objecthunter.smegshots.asset;

public record UploadResult(Outcome outcome, Asset asset) {

    public enum Outcome {
        CREATED,
        DUPLICATE,
        TOMBSTONED
    }

    public static UploadResult created(final Asset asset) {
        return new UploadResult(Outcome.CREATED, asset);
    }

    public static UploadResult existing(final Asset asset) {
        final Outcome outcome = asset.getStatus() == AssetStatus.DELETED ? Outcome.TOMBSTONED : Outcome.DUPLICATE;
        return new UploadResult(outcome, asset);
    }
}
