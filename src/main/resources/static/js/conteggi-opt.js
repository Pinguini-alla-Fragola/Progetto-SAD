const risolviEtichettePeriodo = async (periodo, dati) => {
    const codiciRichiesti = new Set(
        (dati || []).map(item => item?.conteggio?.voce).filter(Boolean)
    );
    if (codiciRichiesti.size === 0) return new Map();

    const trimestri = trimestriNellIntervallo(periodo);
    if (trimestri.length === 0 || trimestri.length > MASSIMO_TRIMESTRI_ETICHETTE) {
        return new Map();
    }

    const risposte = await Promise.all(
        trimestri.map(({ anno, trimestre }) =>
            api(`/api/monitoraggio/categorie?anno=${encodeURIComponent(anno)}&trimestre=${encodeURIComponent(trimestre)}`)
                .catch(() => null)
        )
    );
    if (risposte.some(lista => !Array.isArray(lista))) {
        return new Map();
    }
    return costruisciMappaEtichetteDaListe(risposte, codiciRichiesti);
};
