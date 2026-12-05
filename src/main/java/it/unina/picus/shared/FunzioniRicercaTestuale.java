package it.unina.picus.shared;

import org.hibernate.boot.model.FunctionContributions;
import org.hibernate.boot.model.FunctionContributor;
import org.hibernate.type.StandardBasicTypes;

/**
 * Registra in Hibernate la funzione HQL usata da {@link RicercaTestuale#contiene(String, String)} sul campo e sul
 * modello: porta il testo in minuscolo, lo scompone in forma NFD, rende la sigma finale greca come sigma ordinaria e
 * toglie i segni diacritici, come fa {@link RicercaTestuale} con la parola cercata. {@code normalize} richiede un
 * database con codifica UTF-8.
 *
 * <p>Hibernate la carica come servizio Java, dal file {@code META-INF/services/org.hibernate.boot.model.FunctionContributor}.
 */
public final class FunzioniRicercaTestuale implements FunctionContributor {

    @Override
    public void contributeFunctions(FunctionContributions contributi) {
        contributi.getFunctionRegistry().registerPattern(RicercaTestuale.FUNZIONE,
                "regexp_replace(translate(normalize(lower(?1), NFD), '" + RicercaTestuale.SIGMA_FINALE + "', '"
                        + RicercaTestuale.SIGMA + "'), '" + RicercaTestuale.SEGNI_DIACRITICI + "', '', 'g')",
                contributi.getTypeConfiguration().getBasicTypeRegistry().resolve(StandardBasicTypes.STRING));
    }
}
