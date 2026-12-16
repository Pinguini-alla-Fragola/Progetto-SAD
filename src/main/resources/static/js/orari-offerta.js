/**
 * Orari settimanali per misura: riepilogo compatto, griglia della settimana e pannello laterale che la contiene.
 * Giorni ISO (1 = lunedì) e orari di Roma in HH:mm, senza conversioni di fuso.
 */
import { el, elSvg, pulsante } from './dom.js';

export const GIORNI = ['Lunedì', 'Martedì', 'Mercoledì', 'Giovedì', 'Venerdì', 'Sabato', 'Domenica'];
const BREVI = ['Lun', 'Mar', 'Mer', 'Gio', 'Ven', 'Sab', 'Dom'];
const PRIMA_FASCIA = { inizio: '09:00', fine: '13:00' };
const SCORCIATOIE = [['Feriali', [1, 2, 3, 4, 5]], ['Lun–Sab', [1, 2, 3, 4, 5, 6]], ['Tutti', [1, 2, 3, 4, 5, 6, 7]]];

/** Come il server, unisce le fasce dello stesso giorno sovrapposte o attaccate; una pausa le lascia distinte. */
export function intervalliDelGiorno(fasce, giorno) {
    const uniti = [];
    const ordinati = (fasce ?? []).filter(f => f.giorno === giorno).sort((a, b) => a.inizio.localeCompare(b.inizio));
    for (const fascia of ordinati) {
        const ultimo = uniti.at(-1);
        if (!ultimo || ultimo.fine < fascia.inizio) uniti.push({ ...fascia });
        else if (fascia.fine > ultimo.fine) ultimo.fine = fascia.fine;
    }
    return uniti;
}

function nomiGiorni(giorni) {
    return giorni.length > 2 ? `${BREVI[giorni[0] - 1]}–${BREVI[giorni.at(-1) - 1]}`
        : giorni.map(g => BREVI[g - 1]).join(', ');
}

/**
 * Righe del riepilogo: giorni consecutivi con gli stessi orari diventano un intervallo («Lun–Ven»), e giorni
 * lontani con gli stessi orari stanno sulla stessa riga («Mar, Gio»).
 *
 * @returns {{giorni: string, orari: string}[]}
 */
export function righeRiepilogo(fasce) {
    const gruppi = [];
    for (let giorno = 1; giorno <= 7; giorno++) {
        const orari = intervalliDelGiorno(fasce, giorno).map(f => `${f.inizio}–${f.fine}`).join(' · ');
        if (!orari) continue;
        const ultimo = gruppi.at(-1);
        if (ultimo?.orari === orari && ultimo.giorni.at(-1) === giorno - 1) ultimo.giorni.push(giorno);
        else gruppi.push({ orari, giorni: [giorno] });
    }
    const righe = [];
    for (const { orari, giorni } of gruppi) {
        const stessa = righe.find(riga => riga.orari === orari);
        if (stessa) stessa.parti.push(giorni);
        else righe.push({ orari, parti: [giorni] });
    }
    return righe.map(({ orari, parti }) => ({ giorni: parti.map(nomiGiorni).join(', '), orari }));
}

/** Riepilogo da leggere a colpo d'occhio, uguale per la OPT e per il Banco. */
export function riepilogoOrari(fasce, { vuoto = 'Orari da inserire' } = {}) {
    const righe = righeRiepilogo(fasce);
    if (!righe.length) return el('span', vuoto, 'orari-mancanti');
    const elenco = el('dl', null, 'orari-sintesi');
    for (const { giorni, orari } of righe) {
        const voce = el('div');
        voce.append(el('dt', giorni), el('dd', orari));
        elenco.append(voce);
    }
    return elenco;
}

/** Icona dello sprite comune, decorativa. */
export function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

function conIcona(nome, testo, azione, etichetta) {
    const nodo = pulsante(null, azione, 'btn btn-ghost btn-sm');
    nodo.append(icona(nome), el('span', testo));
    nodo.setAttribute('aria-label', etichetta);
    return nodo;
}

let progressivo = 0;
const nuovoId = prefisso => `${prefisso}-${++progressivo}`;

function campoOra(etichetta, valore) {
    const id = nuovoId('ora');
    const label = el('label', etichetta, 'sr-only');
    label.htmlFor = id;
    const input = el('input', null, 'form-control');
    input.id = id;
    input.type = 'time';
    input.step = 900;
    input.value = valore ?? '';
    return [label, input];
}

/**
 * Griglia della settimana: una riga fissa per giorno con l'interruttore aperto o chiuso, le fasce in linea,
 * «Fascia» per aggiungerne un'altra e «Copia» per riportare gli stessi orari su altri giorni.
 *
 * @param {{giorno:number,inizio:string,fine:string}[]} fasce orari iniziali
 * @param {string} nome nome della misura, per le etichette lette dai lettori di schermo
 */
export function grigliaSettimana(fasce, nome) {
    const nodo = el('fieldset', null, 'settimana');
    nodo.append(el('legend', 'Orari di ' + nome, 'sr-only'));
    const giorni = [];

    function rigaFascia(giorno, { inizio, fine } = {}) {
        const riga = el('div', null, 'intervallo');
        const nomeGiorno = GIORNI[giorno.numero - 1];
        const [etichettaDalle, dalle] = campoOra(nomeGiorno + ', dalle', inizio);
        const [etichettaAlle, alle] = campoOra(nomeGiorno + ', alle', fine);
        const togli = pulsante(null, () => {
            riga.remove();
            if (!giorno.fasce.children.length) giorno.imposta(false);
            else giorno.fasce.querySelector('input')?.focus();
            giorno.controlla();
        }, 'btn-icona');
        togli.append(icona('close'));
        togli.setAttribute('aria-label', 'Togli la fascia di ' + nomeGiorno.toLowerCase());
        const trattino = el('span', '–', 'intervallo-trattino');
        trattino.setAttribute('aria-hidden', 'true');
        riga.append(etichettaDalle, dalle, trattino, etichettaAlle, alle, togli);
        riga.addEventListener('input', () => giorno.controlla());
        giorno.fasce.append(riga);
        return dalle;
    }

    for (const [indice, nomeGiorno] of GIORNI.entries()) {
        const numero = indice + 1;
        const riga = el('div', null, 'giorno');
        const etichetta = el('label', null, 'giorno-nome');
        const interruttore = el('input');
        interruttore.type = 'checkbox';
        interruttore.setAttribute('role', 'switch');
        etichetta.append(interruttore, el('span', nomeGiorno));
        const corpo = el('div', null, 'giorno-orari');
        const lista = el('div', null, 'intervalli');
        const errore = el('p', '', 'giorno-errore');
        errore.setAttribute('role', 'alert');
        corpo.append(el('p', 'Chiuso', 'giorno-chiuso'), lista, errore);
        const azioni = el('div', null, 'giorno-azioni');
        const giorno = {
            numero, nodo: riga, fasce: lista, interruttore,
            aperto: () => interruttore.checked,
            valori() {
                if (!interruttore.checked) return [];
                return [...lista.children].map(r => {
                    const [inizio, fine] = r.querySelectorAll('input');
                    return { giorno: numero, inizio: inizio.value, fine: fine.value };
                });
            },
            /** Segnala la riga del giorno con una fascia incompleta o rovesciata. */
            controlla() {
                const sbagliata = giorno.valori().find(f => !f.inizio || !f.fine || f.fine <= f.inizio);
                riga.toggleAttribute('data-errore', Boolean(sbagliata));
                for (const input of lista.querySelectorAll('input')) input.setAttribute('aria-invalid', String(Boolean(sbagliata)));
                errore.textContent = !sbagliata ? '' : (!sbagliata.inizio || !sbagliata.fine
                    ? 'Indica l’inizio e la fine di ogni fascia.' : 'La fine deve venire dopo l’inizio.');
                return !sbagliata;
            },
            scrivi(intervalli) {
                lista.replaceChildren();
                for (const intervallo of intervalli) rigaFascia(giorno, intervallo);
                giorno.imposta(intervalli.length > 0, false);
                giorno.controlla();
            },
            imposta(aperto, conFuoco = true) {
                interruttore.checked = aperto;
                riga.toggleAttribute('data-aperto', aperto);
                if (aperto && !lista.children.length) {
                    // Un giorno appena aperto riparte dagli orari del giorno aperto più vicino prima di lui.
                    const precedente = giorni.slice(0, indice).reverse().map(g => g.valori()).find(v => v.length);
                    for (const fascia of precedente ?? [PRIMA_FASCIA]) rigaFascia(giorno, fascia);
                }
                if (aperto && conFuoco) lista.querySelector('input')?.focus();
            }
        };
        interruttore.addEventListener('change', () => {
            giorno.imposta(interruttore.checked);
            giorno.controlla();
        });
        azioni.append(
            conIcona('plus', 'Fascia', () => {
                if (!interruttore.checked) giorno.imposta(true, false);
                const ultima = giorno.valori().at(-1)?.fine || '14:00';
                const ora = Number(ultima.slice(0, 2));
                const minuti = ultima.slice(3, 5);
                const inizio = `${String(Math.min(ora + 1, 22)).padStart(2, '0')}:${minuti}`;
                const fine = `${String(Math.min(ora + 4, 23)).padStart(2, '0')}:${minuti}`;
                rigaFascia(giorno, { inizio, fine }).focus();
                giorno.controlla();
            }, 'Aggiungi una fascia a ' + nomeGiorno.toLowerCase()),
            conIcona('copy', 'Copia', evento => apriCopia(evento.currentTarget ?? evento.target, giorno),
                'Copia gli orari di ' + nomeGiorno.toLowerCase() + ' su altri giorni')
        );
        azioni.lastElementChild.setAttribute('aria-haspopup', 'dialog');
        riga.append(etichetta, corpo, azioni);
        giorni.push(giorno);
        nodo.append(riga);
    }

    // Riquadro «Copia su»: scorciatoie e giorni a scelta, subito sotto il giorno di partenza.
    const copia = el('div', null, 'copia-pannello');
    copia.setAttribute('role', 'dialog');
    copia.hidden = true;
    let invocante = null;
    function chiudiCopia() {
        copia.hidden = true;
        invocante?.focus();
    }
    function apriCopia(pulsanteCopia, origine) {
        invocante = pulsanteCopia;
        const titoloId = nuovoId('copia');
        const titolo = el('p', `Copia gli orari di ${GIORNI[origine.numero - 1].toLowerCase()} su`, 'copia-titolo');
        titolo.id = titoloId;
        copia.setAttribute('aria-labelledby', titoloId);
        const caselle = el('div', null, 'copia-giorni');
        for (const [indice, breve] of BREVI.entries()) {
            const voce = el('label', null, 'copia-chip');
            const casella = el('input');
            casella.type = 'checkbox';
            casella.value = String(indice + 1);
            casella.checked = indice + 1 === origine.numero;
            casella.disabled = indice + 1 === origine.numero;
            voce.append(casella, el('span', breve));
            caselle.append(voce);
        }
        const libere = () => [...caselle.querySelectorAll('input')].filter(c => !c.disabled);
        const rapide = el('div', null, 'copia-rapide');
        for (const [testo, insieme] of SCORCIATOIE) {
            rapide.append(pulsante(testo, () => {
                for (const casella of libere()) casella.checked = insieme.includes(Number(casella.value));
            }));
        }
        const azioni = el('div', null, 'picus-actions');
        azioni.append(pulsante('Annulla', chiudiCopia, 'btn btn-ghost btn-sm'), pulsante('Copia', () => {
            const sorgente = origine.valori();
            for (const casella of libere().filter(c => c.checked)) giorni[Number(casella.value) - 1].scrivi(sorgente);
            chiudiCopia();
        }, 'btn btn-primary btn-sm'));
        copia.replaceChildren(titolo, rapide, caselle, azioni);
        if (typeof origine.nodo.after === 'function') origine.nodo.after(copia);
        else nodo.append(copia);
        copia.hidden = false;
        rapide.querySelector('button')?.focus();
    }
    copia.addEventListener('keydown', evento => {
        if (evento.key !== 'Escape') return;
        evento.preventDefault();
        evento.stopPropagation();
        chiudiCopia();
    });
    nodo.append(copia);

    const griglia = {
        nodo,
        giorni,
        /** Le fasce della griglia, o null dopo aver segnalato i giorni da correggere. */
        leggi() {
            const validi = giorni.map(g => g.controlla());
            const primo = giorni.find((g, i) => !validi[i]);
            if (primo) {
                primo.fasce.querySelector('[aria-invalid="true"]')?.focus();
                return null;
            }
            return giorni.flatMap(g => g.valori());
        },
        scrivi(nuove) {
            for (const giorno of giorni) {
                giorno.scrivi((nuove ?? []).filter(f => f.giorno === giorno.numero)
                    .sort((a, b) => a.inizio.localeCompare(b.inizio))
                    .map(({ inizio, fine }) => ({ inizio, fine })));
            }
        }
    };
    griglia.scrivi(fasce);
    return griglia;
}

/**
 * Pannello laterale con gli orari di una misura, lo stesso per l'offerta attuale e per la dichiarazione. Durante
 * il salvataggio resta fermo; un errore resta nel pannello, con gli orari ancora da correggere.
 *
 * @param {object} opzioni
 * @param {string} opzioni.codice codice della misura
 * @param {string} opzioni.nome nome della misura
 * @param {{giorno:number,inizio:string,fine:string}[]} opzioni.fasce orari di partenza
 * @param {{titolo:string, fasce:object[]}[]} [opzioni.sorgenti] altre misure da cui copiare gli orari
 * @param {(fasce: object[]) => Promise<void> | void} opzioni.salva salvataggio; se lancia, il pannello resta aperto
 * @param {() => void} [opzioni.allaChiusura] chiamata dopo la chiusura, per riportare il fuoco
 * @returns {HTMLDialogElement}
 */
export function apriPannelloOrari({ codice, nome, fasce, sorgenti = [], salva, allaChiusura }) {
    const dialogo = el('dialog', null, 'pannello-orari');
    const titoloId = nuovoId('pannello-orari');
    const testa = el('header', null, 'po-testa');
    const intestazione = el('div');
    const titolo = el('h2', nome);
    titolo.id = titoloId;
    dialogo.setAttribute('aria-labelledby', titoloId);
    intestazione.append(el('p', codice, 'po-codice'), titolo,
        el('p', 'Giorni e fasce in cui erogate la misura. Per il Banco sono un’indicazione.', 'po-sotto'));
    const chiudi = pulsante(null, () => dialogo.close(), 'btn-icona po-chiudi');
    chiudi.setAttribute('aria-label', 'Chiudi');
    chiudi.append(icona('close'));
    testa.append(intestazione, chiudi);

    const griglia = grigliaSettimana(fasce, nome);
    const corpo = el('div', null, 'po-corpo');
    // Tutto ciò che cambia la griglia: durante il salvataggio resta fermo, così il pannello mostra ciò che è partito.
    const modificabili = [griglia.nodo];
    if (sorgenti.length) {
        const parti = el('div', null, 'parti-da');
        const etichetta = el('label', 'Parti dagli orari di', 'campo');
        const scelta = el('select', null, 'form-control');
        scelta.dataset.nativo = '';
        scelta.append(new Option('Scegli una misura', ''),
            ...sorgenti.map((sorgente, indice) => new Option(sorgente.titolo, String(indice))));
        etichetta.append(scelta);
        const copiaQui = pulsante('Copia qui', () => {
            if (scelta.value !== '') griglia.scrivi(sorgenti[Number(scelta.value)].fasce);
        });
        modificabili.push(scelta, copiaQui);
        parti.append(etichetta, copiaQui);
        corpo.append(parti);
    }
    corpo.append(griglia.nodo);

    const piede = el('footer', null, 'po-piede');
    const esito = el('p', '', 'picus-esito picus-errore');
    esito.setAttribute('role', 'alert');
    const annulla = pulsante('Annulla', () => dialogo.close(), 'btn btn-secondary');
    let occupato = false;
    function blocca(stato) {
        occupato = stato;
        for (const controllo of [...modificabili, annulla, conferma, chiudi]) controllo.disabled = stato;
        dialogo.setAttribute('aria-busy', String(stato));
    }
    const conferma = pulsante('Salva orari', async () => {
        esito.textContent = '';
        const valori = griglia.leggi();
        if (!valori) return;
        if (!valori.length) {
            esito.textContent = 'Apri almeno un giorno con una fascia.';
            return;
        }
        blocca(true);
        try {
            await salva(valori);
            blocca(false);
            dialogo.close();
        } catch (causa) {
            esito.textContent = causa?.campi?.versione || causa?.message || 'Orari non salvati. Riprova.';
            blocca(false);
        }
    }, 'btn btn-primary');
    const pulsanti = el('div', null, 'picus-actions');
    pulsanti.append(annulla, conferma);
    piede.append(esito, pulsanti);

    dialogo.append(testa, corpo, piede);
    dialogo.addEventListener('cancel', evento => {
        if (occupato) evento.preventDefault();
    });
    // Un clic sullo sfondo, fuori dal pannello, lo chiude come «Annulla».
    dialogo.addEventListener('click', evento => {
        if (evento.target === dialogo && !occupato) dialogo.close();
    });
    dialogo.addEventListener('close', () => {
        dialogo.remove();
        allaChiusura?.();
    }, { once: true });
    document.body.append(dialogo);
    dialogo.showModal();
    const primoAperto = griglia.giorni.find(g => g.aperto());
    (primoAperto?.fasce.querySelector('input') ?? griglia.giorni[0].interruttore).focus();
    return dialogo;
}
