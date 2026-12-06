package it.unina.picus.utenze.interno.persistenza;

import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Salva il tema con il suo codice. Un codice che l'elenco non prevede più si legge come il tema predefinito: togliere
 * un tema non impedisce di caricare gli account che l'avevano scelto.
 */
@Converter
class TemaInterfacciaJpa implements AttributeConverter<TemaInterfaccia, String> {

    @Override
    public String convertToDatabaseColumn(TemaInterfaccia tema) {
        return (tema == null ? TemaInterfaccia.PREDEFINITO : tema).name();
    }

    @Override
    public TemaInterfaccia convertToEntityAttribute(String codice) {
        return TemaInterfaccia.conCodice(codice).orElse(TemaInterfaccia.PREDEFINITO);
    }
}
