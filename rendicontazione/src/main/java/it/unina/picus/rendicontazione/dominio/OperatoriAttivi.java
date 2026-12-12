package it.unina.picus.rendicontazione.dominio;

import java.util.Set;
import java.util.UUID;

/** Operatori attivi confermati da Utenze al momento della lettura: la fonte della completezza di un trimestre. */
public interface OperatoriAttivi {

    /**
     * @return gli account degli operatori attivi adesso
     * @throws UtenzeNonDisponibiliException se Utenze non risponde
     */
    Set<UUID> confermati();
}
