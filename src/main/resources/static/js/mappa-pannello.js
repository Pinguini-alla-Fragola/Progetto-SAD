/**
 * Pannello che si apre toccando un'icona della mappa: elenca gli erogatori di quella sede con le stesse azioni
 * dell'elenco (chiedere la disponibilità, assegnare). Sul telefono è un foglio che sale dal basso, sul computer una
 * scheda in basso a sinistra: in entrambi i casi la mappa resta visibile e si può continuare a spostarla.
 */
import { el, mantieniComandoVisibile, riordinaFigli } from './dom.js';
import { guidaCarico, mostraCarico } from './carico-erogatori.js';

const SIMBOLI = { banco: 'building', municipio: 'building', opt: 'people', gruppo: 'people' };

function simbolo(nome) {
    const ns = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(ns, 'svg');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('aria-hidden', 'true');
    const uso = document.createElementNS(ns, 'use');
    uso.setAttribute('href', '/img/icons.svg#' + nome);
    svg.append(uso);
    return svg;
}

/**
 * @param {HTMLElement} contenitore riquadro della mappa in cui inserire il pannello
 * @param {object} opzioni
 * @param {(voce: object) => {meta: string, esito?: string, testoEsito?: string}} opzioni.descriviVoce
 * @param {(voce: object) => HTMLElement[]} opzioni.azioniVoce pulsanti per l'erogatore della voce
 * @param {Function} [opzioni.carichi] quadro completo prima dei filtri
 * @param {Function} [opzioni.riprova] rilegge insieme lista e mappa
 * @param {() => void} [opzioni.onChiudi]
 * @param {AbortSignal} [opzioni.signal]
 */
export function creaPannelloSede(contenitore, { descriviVoce, azioniVoce, carichi, riprova, onChiudi = () => {}, signal } = {}) {
    const pannello = el('section', null, 'mappa-pannello');
    pannello.id = 'mappa-pannello';
    pannello.hidden = true;
    pannello.setAttribute('role', 'dialog');
    pannello.setAttribute('aria-modal', 'false');
    pannello.setAttribute('aria-labelledby', 'mappa-pannello-titolo');
    contenitore.append(pannello);
    let sedeAperta = null;
    let origine = null;
    const guida = carichi ? guidaCarico(riprova) : null;
    const righe = new Map();
    const aggiornaCarichi = () => {
        if (!sedeAperta || !guida) return;
        const quadro = carichi();
        const voci = [...righe.keys()];
        mantieniComandoVisibile(pannello, voci, () => {
            guida.aggiorna(quadro);
            for (const [riga, candidato] of righe) {
                mostraCarico(riga.querySelector('.erogatore-carico'), candidato, quadro);
            }
            if (!quadro.aggiornato || !voci.length) return;
            const ordine = riga => quadro.posizione(righe.get(riga));
            riordinaFigli(pannello.querySelector('.mappa-pannello-elenco'),
                voci.sort((a, b) => ordine(a) - ordine(b)), pannello);
        });
    };

    const chiudi = ({ restituisciFocus = true } = {}) => {
        if (!sedeAperta) return;
        sedeAperta = null;
        righe.clear();
        pannello.hidden = true;
        pannello.replaceChildren();
        onChiudi();
        if (restituisciFocus) origine?.focus?.({ preventScroll: true });
        origine = null;
    };

    const apri = (sede, elementoOrigine = null) => {
        sedeAperta = sede;
        righe.clear();
        origine = elementoOrigine;
        const testata = el('header', null, 'mappa-pannello-testata');
        const segno = el('span', null, 'mappa-pannello-segno mappa-pannello-segno-' + sede.tipo);
        if (sede.foto) {
            const foto = el('img');
            foto.src = sede.foto;
            foto.alt = '';
            foto.width = 40;
            foto.height = 40;
            foto.decoding = 'async';
            segno.append(foto);
        } else {
            segno.append(simbolo(SIMBOLI[sede.tipo] || 'pin'));
        }
        const testi = el('div', null, 'mappa-pannello-testi');
        const titolo = el('h3', sede.titolo);
        titolo.id = 'mappa-pannello-titolo';
        testi.append(titolo, el('p', sede.sottotitolo, 'picus-meta'));
        if (sede.indirizzo) testi.append(el('p', sede.indirizzo, 'mappa-pannello-indirizzo'));
        if (sede.tipo === 'opt' && !sede.sedeIndicata) {
            testi.append(el('p', 'Sede non ancora indicata: l’icona è sul municipio del comune.', 'mappa-pannello-nota'));
        }
        const chiudiBtn = el('button', null, 'mappa-pannello-chiudi');
        chiudiBtn.type = 'button';
        chiudiBtn.setAttribute('aria-label', 'Chiudi');
        chiudiBtn.append(simbolo('close'));
        chiudiBtn.addEventListener('click', () => chiudi());
        testata.append(segno, testi, chiudiBtn);

        const elenco = el('ul', null, 'mappa-pannello-elenco');
        if (!sede.voci.length) {
            elenco.append(el('li', 'Nessun operatore interno compatibile con questa richiesta.', 'mappa-pannello-vuoto'));
        }
        for (const voce of sede.voci) {
            const { meta, esito, testoEsito } = descriviVoce(voce);
            const riga = el('li', null, 'mappa-pannello-voce');
            const testo = el('div', null, 'mappa-pannello-voce-testo');
            testo.append(el('strong', voce.candidato.erogatore.nomeVisualizzato), el('p', meta, 'picus-meta'));
            if (guida) {
                testo.append(el('p', null, 'erogatore-carico'));
                righe.set(riga, voce.candidato);
            }
            if (esito) {
                const stato = el('span', testoEsito, 'badge-stato');
                stato.dataset.esito = esito;
                testo.append(stato);
            }
            const azioni = el('div', null, 'mappa-pannello-azioni');
            azioni.append(...azioniVoce(voce));
            riga.append(testo, azioni);
            elenco.append(riga);
        }
        pannello.replaceChildren(testata, elenco);
        if (guida) elenco.before(guida.box);
        pannello.scrollTop = 0;
        aggiornaCarichi();
        pannello.hidden = false;
        chiudiBtn.focus({ preventScroll: true });
    };

    pannello.addEventListener('keydown', event => {
        if (event.key === 'Escape') {
            event.preventDefault();
            event.stopPropagation();
            chiudi();
        }
    }, { signal });
    // Le dita che scorrono l'elenco non devono spostare la mappa sotto.
    pannello.addEventListener('pointerdown', event => event.stopPropagation(), { signal });
    pannello.addEventListener('wheel', event => event.stopPropagation(), { signal });

    return { apri, chiudi, aggiornaCarichi, sedeAperta: () => sedeAperta, elemento: pannello };
}
