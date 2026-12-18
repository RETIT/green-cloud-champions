package io.retit.greencloudchampions.team;

public enum CloudProvider {
    AWS("AWS"),
    AZURE("Azure"),
    GCP("GCP");

    /** As the pages show it. */
    public final String label;

    CloudProvider(String label) {
        this.label = label;
    }
}
