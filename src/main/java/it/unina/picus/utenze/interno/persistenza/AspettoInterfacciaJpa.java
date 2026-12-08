package it.unina.picus.utenze.interno.persistenza;

import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Salva l'aspetto con il suo codice. Un codice che l'elenco non prevede più si legge come l'aspetto predefinito, come
 * per il tema.
 */
@Converter
class AspettoInterfacciaJpa implements AttributeConverter<AspettoInterfaccia, String> {

    @Override
    public String convertToDatabaseColumn(AspettoInterfaccia aspetto) {
        return (aspetto == null ? AspettoInterfaccia.PREDEFINITO : aspetto).name();
    }

    @Override
    public AspettoInterfaccia convertToEntityAttribute(String codice) {
        return AspettoInterfaccia.conCodice(codice).orElse(AspettoInterfaccia.PREDEFINITO);
    }
}
