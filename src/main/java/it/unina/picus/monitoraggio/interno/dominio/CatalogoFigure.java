package it.unina.picus.monitoraggio.interno.dominio;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Figure professionali salvate dal Banco, in un solo elenco con una sola revisione. Chi salva una scheda blocca
 * l'elenco in lettura e chi lo cambia in scrittura: una figura non sparisce fra la scelta dell'operatore e il
 * salvataggio della sua scheda.
 */
public interface CatalogoFigure {

    /** {@return l'elenco in vigore, con la sua revisione} */
    FigureProfessionali figure();

    /**
     * Blocca l'elenco in lettura fino al termine della transazione, mentre una scheda si salva: un cambio concorrente
     * del Banco attende il commit.
     *
     * @return l'elenco in vigore
     */
    FigureProfessionali bloccaPerScheda();

    /**
     * Blocca l'elenco in modo esclusivo fino al termine della transazione: attende le schede in corso di salvataggio
     * e serializza i salvataggi concorrenti del Banco.
     *
     * @return l'elenco in vigore
     */
    FigureProfessionali bloccaInScrittura();

    /** {@return quante schede dichiarano ogni figura; una figura che nessuna scheda dichiara manca} */
    Map<UUID, Long> schedePerFigura();

    /**
     * Sostituisce l'elenco bloccato con {@link #bloccaInScrittura}: le figure assenti si eliminano, le nuove si
     * aggiungono, le altre prendono nome, stato e posizione ricevuti. La revisione cresce di uno.
     *
     * @param figure nuovo elenco, già controllato da {@link RegoleFigure}, in ordine
     * @return l'elenco salvato con la nuova revisione
     */
    FigureProfessionali salva(List<FiguraProfessionale> figure);
}
