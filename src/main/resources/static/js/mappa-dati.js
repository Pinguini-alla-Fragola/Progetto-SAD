import { ultimiContatti, ultimoContatto } from './contatti-erogatori.js';

/**
 * Dati dei comuni sulla mappa: chiavi di catalogo e classificazione dei candidati. Adiacenze e confini li scrive nel
 * GeoJSON scripts/genera_catalogo_campania.py: il browser non li ricalcola.
 */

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
    const ultimi = ultimiContatti(contatti);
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
        const ultimo = ultimoContatto(ultimi, erogatore);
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
