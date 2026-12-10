/** Dati dei comuni sulla mappa: chiavi di catalogo, adiacenze e confini dal GeoJSON, classificazione dei candidati. */

/**
 * Chiave di catalogo di un comune. Il server e il GeoJSON (`codiceCatalogo`) usano già i codici del catalogo,
 * alias storici compresi: la loro corrispondenza con i codici ISTAT sta solo in scripts/genera_catalogo_campania.py.
 *
 * @param {string|null|undefined} codice
 * @returns {string}
 */
export function normalizzaChiaveComune(codice) {
    return codice ? String(codice).trim() : '';
}

/**
 * Chiavi dei comuni in cui l'erogatore compare sulla mappa: quello che lo rende compatibile, poi gli altri comuni di
 * lavoro vicini alla richiesta che un operatore ha indicato nel profilo. Senza ripetizioni.
 *
 * @param {{comuneCodice?: string, altriComuni?: string[]}} erogatore
 * @returns {string[]}
 */
export function chiaviComuniErogatore(erogatore) {
    const codici = [erogatore?.comuneCodice, ...(Array.isArray(erogatore?.altriComuni) ? erogatore.altriComuni : [])];
    return [...new Set(codici.map(normalizzaChiaveComune).filter(Boolean))];
}

export function calcolaAdiacenzeComuni(geojson) {
    const proprietariPerSegmento = new Map();
    const adiacenze = new Map();
    const features = Array.isArray(geojson?.features) ? geojson.features : [];

    for (const feature of features) {
        const props = feature?.properties || {};
        const chiave = normalizzaChiaveComune(props.codiceCatalogo || props.codiceIstat);
        if (!chiave) continue;
        if (!adiacenze.has(chiave)) adiacenze.set(chiave, new Set());
        const geom = feature?.geometry;
        if (!geom) continue;
        const poligoni = geom.type === 'Polygon'
            ? [geom.coordinates]
            : geom.type === 'MultiPolygon'
                ? geom.coordinates
                : [];

        for (const poligono of poligoni) {
            for (const anello of poligono) {
                if (!Array.isArray(anello) || anello.length < 2) continue;
                for (let i = 0; i < anello.length - 1; i++) {
                    const p0 = anello[i];
                    const p1 = anello[i + 1];
                    if (!p0 || !p1) continue;
                    const a = `${Number(p0[0]).toFixed(5)},${Number(p0[1]).toFixed(5)}`;
                    const b = `${Number(p1[0]).toFixed(5)},${Number(p1[1]).toFixed(5)}`;
                    if (a === b) continue;
                    const chiaveSeg = a < b ? `${a}|${b}` : `${b}|${a}`;
                    let set = proprietariPerSegmento.get(chiaveSeg);
                    if (!set) {
                        set = new Set();
                        proprietariPerSegmento.set(chiaveSeg, set);
                    }
                    set.add(chiave);
                }
            }
        }
    }

    for (const proprietari of proprietariPerSegmento.values()) {
        if (proprietari.size < 2) continue;
        const lista = Array.from(proprietari);
        for (let i = 0; i < lista.length; i++) {
            for (let j = i + 1; j < lista.length; j++) {
                adiacenze.get(lista[i]).add(lista[j]);
                adiacenze.get(lista[j]).add(lista[i]);
            }
        }
    }

    const risultato = new Map();
    for (const [chiave, vicini] of adiacenze) {
        risultato.set(chiave, Array.from(vicini).sort((a, b) => a.localeCompare(b)));
    }
    return risultato;
}

/** Segmenti di costa e confine regionale (un solo comune) e confini tra province diverse. */
export function calcolaConfini(geojson) {
    const segmenti = new Map();
    for (const { properties, geometry } of geojson?.features ?? []) {
        const poligoni = geometry?.type === 'Polygon' ? [geometry.coordinates]
            : geometry?.type === 'MultiPolygon' ? geometry.coordinates : [];
        for (const anello of poligoni.flat()) {
            for (let i = 0; i < anello.length - 1; i++) {
                const a = anello[i].slice(0, 2).map(n => n.toFixed(5)).join();
                const b = anello[i + 1].slice(0, 2).map(n => n.toFixed(5)).join();
                if (a === b) continue;
                const chiave = a < b ? a + '|' + b : b + '|' + a;
                const noto = segmenti.get(chiave);
                if (noto) noto.province.add(properties?.siglaProvincia);
                if (noto) noto.volte++;
                else segmenti.set(chiave, { linea: [anello[i], anello[i + 1]], volte: 1, province: new Set([properties?.siglaProvincia]) });
            }
        }
    }
    const esterni = [];
    const province = [];
    for (const { linea, volte, province: sigle } of segmenti.values()) {
        if (volte === 1) esterni.push(linea);
        else if (sigle.size > 1) province.push(linea);
    }
    return {
        esterni: { type: 'MultiLineString', coordinates: esterni },
        province: { type: 'MultiLineString', coordinates: province }
    };
}

export function formattaTerritorio(props) {
    if (!props?.provincia) return '';
    const prefisso = props.cittaMetropolitana ? 'Città metropolitana di ' : 'Provincia di ';
    return props.siglaProvincia
        ? `${prefisso}${props.provincia} (${props.siglaProvincia})`
        : `${prefisso}${props.provincia}`;
}

export function classificaComuneSuMappa(voce) {
    if (!voce) {
        return {
            classeCss: 'comune-forma',
            statoTesto: 'Comune senza erogatori compatibili',
            haConfermato: false
        };
    }
    const haConfermato = voce.confermati > 0;
    const classi = ['comune-forma', 'comune-interattivo'];
    if (voce.isRichiesta) {
        classi.push('comune-richiesta');
        if (voce.locali.length > 0) classi.push('comune-stesso-con-candidati');
    } else if (voce.locali.length > 0) {
        const soloDeclinati = voce.nonDisponibili === voce.locali.length;
        classi.push(soloDeclinati ? 'comune-limitrofo-non-disponibile' : 'comune-limitrofo-con-candidati');
    }
    if (haConfermato) {
        classi.push('comune-confermato');
    }

    const parti = [];
    if (voce.isRichiesta) {
        parti.push(voce.locali.length > 0 ? 'Comune della richiesta (stesso comune)' : 'Comune della richiesta (nessun erogatore locale)');
    } else {
        parti.push(voce.nonDisponibili === voce.locali.length
            ? 'Comune limitrofo (indisponibilità già comunicata)'
            : 'Comune limitrofo compatibile');
    }
    if (haConfermato) {
        parti.push('disponibilità confermata');
    } else if (voce.inAttesa > 0) {
        parti.push('riscontro in attesa');
    } else if (voce.daVerificare > 0) {
        parti.push('compatibilità territoriale da verificare');
    }
    return {
        classeCss: classi.join(' '),
        statoTesto: parti.join(' · '),
        haConfermato
    };
}

export function riepilogaTerritoriCandidati({
    comuneCodice = '',
    comuneIstat = '',
    comuneNome = '',
    comuneTerritorio = '',
    candidati = [],
    contatti = []
} = {}) {
    const ultimi = new Map(contatti.map(c => [c.erogatoreId + '|' + c.ambito, c]));
    const chiaveRichiesta = normalizzaChiaveComune(comuneCodice || comuneIstat);
    const mappaPerChiave = new Map();

    const assicuratiVoce = (chiave, base = {}) => {
        if (!mappaPerChiave.has(chiave)) {
            mappaPerChiave.set(chiave, {
                chiave,
                codiceIstat: base.codiceIstat || '',
                nome: base.nome || chiave,
                territorio: base.territorio || '',
                isRichiesta: chiave === chiaveRichiesta,
                ambitoPrincipale: chiave === chiaveRichiesta ? 'STESSO_COMUNE' : 'COMUNE_LIMITROFO',
                locali: [],
                confermati: 0,
                inAttesa: 0,
                daVerificare: 0,
                nonDisponibili: 0
            });
        }
        return mappaPerChiave.get(chiave);
    };

    if (chiaveRichiesta) {
        assicuratiVoce(chiaveRichiesta, {
            codiceIstat: comuneIstat || '',
            nome: comuneNome || chiaveRichiesta,
            territorio: comuneTerritorio || ''
        });
    }

    let localiTotali = 0;
    let remotiTotali = 0;
    let confermatiLocaliTotali = 0;

    for (const candidato of candidati) {
        const erogatore = candidato?.erogatore;
        if (!erogatore) continue;
        const ultimo = ultimi.get(erogatore.accountId + '|' + erogatore.ambito) || null;
        if (erogatore.ambito === 'CENTRO_PICUS_A_DISTANZA') {
            remotiTotali++;
            continue;
        }
        localiTotali++;
        if (ultimo?.esito === 'DISPONIBILE') confermatiLocaliTotali++;
        // Chi lavora in più comuni vicini conta in ognuno, ma una volta sola nei totali.
        for (const chiave of chiaviComuniErogatore(erogatore)) {
            const voce = assicuratiVoce(chiave, {
                nome: chiave === chiaveRichiesta ? (comuneNome || chiave) : chiave,
                territorio: chiave === chiaveRichiesta ? (comuneTerritorio || '') : ''
            });
            voce.locali.push({ candidato, ultimo });
            if (ultimo?.esito === 'DISPONIBILE') {
                voce.confermati++;
            } else if (ultimo?.esito === 'IN_ATTESA') {
                voce.inAttesa++;
            } else if (ultimo?.esito === 'NON_DISPONIBILE') {
                voce.nonDisponibili++;
            } else {
                voce.daVerificare++;
            }
        }
    }

    const comuniRilevanti = Array.from(mappaPerChiave.values()).sort((a, b) => {
        if (a.isRichiesta !== b.isRichiesta) return a.isRichiesta ? -1 : 1;
        if (b.confermati !== a.confermati) return b.confermati - a.confermati;
        const attiviA = a.locali.length - a.nonDisponibili;
        const attiviB = b.locali.length - b.nonDisponibili;
        if (attiviB !== attiviA) return attiviB - attiviA;
        if (b.locali.length !== a.locali.length) return b.locali.length - a.locali.length;
        return a.nome.localeCompare(b.nome, 'it', { sensitivity: 'base' });
    });

    return {
        chiaveRichiesta,
        comuniRilevanti,
        mappaPerChiave,
        localiTotali,
        remotiTotali,
        confermatiLocaliTotali
    };
}

export function descriviConteggiVoce(voce) {
    const n = voce.locali.length;
    if (n === 0) return '0 erogatori locali compatibili';
    const parti = [n === 1 ? '1 erogatore compatibile' : `${n} erogatori compatibili`];
    if (voce.confermati > 0) {
        parti.push(voce.confermati === 1 ? '1 disponibilità confermata' : `${voce.confermati} disponibilità confermate`);
    } else if (voce.inAttesa > 0) {
        parti.push(`${voce.inAttesa} in attesa di riscontro`);
    } else if (voce.daVerificare > 0) {
        parti.push('compatibilità territoriale (da contattare)');
    } else if (voce.nonDisponibili > 0) {
        parti.push(`${voce.nonDisponibili} non disponibili`);
    }
    return parti.join(' · ');
}
