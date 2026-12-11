package it.unina.picus.shared.eventi;

/** Chi pubblica l'outbox e vuole partire appena una transazione ha scritto un evento. */
@FunctionalInterface
interface SvegliaRelay {

    /** Chiede un giro di pubblicazione, senza aspettarlo. */
    void sveglia();
}
