package no.kartverket.altinnmanagement.client

/** The languages Altinn answers in. Altinn answers in Bokmål for a language it does not know. */
public enum class AltinnLanguage(internal val tag: String) {
    NB("nb-NO"),
    NN("nn-NO"),
    EN("en-US"),
}
