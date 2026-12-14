import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { messaggioErrore, mostraErroreSuControllo, pulisciErroriForm } from './esiti-form.js';

export const ENDPOINT_FIGURE = '/api/monitoraggio/configurazione-figure';
const CONFLITTO = 'Un altro account del Banco ha cambiato le figure nel frattempo: ora vedi quelle in vigore. '
    + 'Se serve, ripeti la modifica.';
const NOME_MANCANTE = 'Indica il nome della figura.';

/** Il nome scritto, senza spazi in più: lo stesso confronto del server per i nomi uguali. */
const pulito = nome => nome.trim().replace(/\s+/g, ' ');

/** L'elenco nella forma del salvataggio: una figura nuova non ha identificativo. */
export function corpoFigure(figure, versioneRecord) {
    return {
        figure: figure.map(({ id, nome, attiva }) => (id ? { id, nome, attiva } : { nome, attiva })),
        versioneRecord
    };
}

/**
 * Collega la scheda Figure professionali delle impostazioni del Banco: le figure che gli operatori aggiungono come
 * voci nella scheda trimestrale. Ogni riga ha il nome, «Rinomina» e la levetta che la rende sceglibile; «Nuova» apre
 * una finestra con il solo nome. Una figura che nessuna scheda dichiara si elimina dalla finestra «Rinomina»; una
 * usata si spegne. Ogni modifica salva tutto l'elenco con la revisione letta: un 409 rilegge quello in vigore.
 *
 * Ogni lettura e ogni salvataggio aprono un turno e valgono solo i risultati del turno in corso: una rilettura partita
 * prima di un salvataggio non riporta a video l'elenco di prima.
 *
 * @param {{segui?: typeof iscrivi, documento?: Document}} [dipendenze] sostituibili nei test
 */
export async function initFigureProfessionaliBanco({ segui = iscrivi, documento = document } = {}) {
    const byId = id => documento.getElementById(id);
    const pannello = byId('impostazioni-figure');
    const elenco = byId('figure-elenco');
    const nuova = byId('nuova-figura');
    const riprova = byId('riprova-figure');
    const esito = byId('figure-esito');
    const dialogo = byId('dialogo-figura');
    if (!pannello || !elenco || !nuova || !riprova || !esito || !dialogo) return;
    const form = dialogo.querySelector('form');
    const campoNome = form.elements.namedItem('nome');
    const titoloDialogo = dialogo.querySelector('h2');
    const conferma = form.querySelector('button[type="submit"]');
    const elimina = form.querySelector('[data-elimina]');
    const annulla = form.querySelector('[data-annulla]');

    // L'elenco letto, con la revisione che il server confronta a ogni salvataggio.
    let stato = null;
    let inCorso = false;
    let turno = 0;
    const turnoAttuale = () => {
        const mio = turno;
        return () => mio === turno;
    };
    const leggiDalServer = opzioni => api(ENDPOINT_FIGURE, { condividi: false, sblocco: true, ...opzioni });

    /** Il controllo che ha il fuoco nell'elenco, per ridarglielo dopo averlo ridisegnato. */
    const fuocoNellElenco = () => {
        const attivo = documento.activeElement;
        return attivo && elenco.contains(attivo) ? attivo.dataset?.fuoco ?? null : null;
    };

    const riga = figura => {
        const nodo = el('li', null, figura.attiva ? 'figura' : 'figura figura-spenta');
        const azioni = el('div', null, 'figura-azioni');
        const rinomina = el('button', 'Rinomina', 'btn btn-ghost btn-sm');
        rinomina.type = 'button';
        rinomina.setAttribute('aria-label', `Rinomina ${figura.nome}`);
        rinomina.dataset.fuoco = `rinomina-${figura.id}`;
        rinomina.addEventListener('click', () => void apriRinomina(figura, rinomina));
        const leva = el('button', null, 'leva');
        leva.type = 'button';
        leva.setAttribute('role', 'switch');
        leva.setAttribute('aria-checked', String(figura.attiva));
        leva.setAttribute('aria-label', `${figura.nome}: si può scegliere`);
        leva.dataset.fuoco = `leva-${figura.id}`;
        leva.disabled = inCorso;
        leva.addEventListener('click', () => void cambiaAttiva(figura));
        azioni.append(rinomina, leva);
        nodo.append(el('h3', figura.nome), azioni);
        return nodo;
    };

    const disegna = letto => {
        const fuoco = fuocoNellElenco();
        stato = letto;
        elenco.replaceChildren(...letto.figure.map(riga));
        elenco.removeAttribute('aria-busy');
        elenco.hidden = false;
        nuova.hidden = false;
        riprova.hidden = true;
        if (fuoco) elenco.querySelector(`[data-fuoco="${fuoco}"]`)?.focus();
    };
    const nonLetto = messaggio => {
        stato = null;
        elenco.replaceChildren();
        elenco.hidden = true;
        nuova.hidden = true;
        esito.textContent = messaggio;
        riprova.hidden = false;
    };
    const occupa = attivo => {
        inCorso = attivo;
        nuova.disabled = attivo || !stato;
        for (const leva of elenco.querySelectorAll('.leva')) leva.disabled = attivo;
        if (attivo) elenco.setAttribute('aria-busy', 'true');
        else elenco.removeAttribute('aria-busy');
    };

    /** Legge le figure in vigore, anche con un'altra lettura in corso: quella vecchia non conta più. */
    const leggi = async () => {
        turno += 1;
        const attuale = turnoAttuale();
        occupa(true);
        esito.textContent = '';
        riprova.hidden = true;
        try {
            const letto = await leggiDalServer();
            if (attuale()) disegna(letto);
        } catch (errore) {
            if (attuale()) nonLetto(errore.message);
        } finally {
            if (attuale()) occupa(false);
        }
    };

    /**
     * Salva l'elenco con la revisione di {@code base}, l'elenco su cui l'utente ha deciso: di norma quello a video. Un
     * 409 rilegge quello in vigore e lo dice; per un'eliminazione rifiutata a revisione invariata usa il testo del
     * server, che spiega perché non si può. Gli errori dei campi tornano a chi ha chiamato.
     *
     * @returns {Promise<{salvato: boolean, conflitto?: boolean, campi?: Record<string, string>, messaggio?: string}>}
     */
    const salva = async (figure, { eliminazione = false, base = stato } = {}) => {
        // Un salvataggio apre un turno: la rilettura automatica già in volo porta l'elenco di prima e non conta più.
        turno += 1;
        const attuale = turnoAttuale();
        occupa(true);
        esito.textContent = '';
        try {
            const salvato = await api(ENDPOINT_FIGURE, {
                method: 'PUT', sblocco: true, body: corpoFigure(figure, base.versioneRecord)
            });
            if (!attuale()) return { salvato: false };
            disegna(salvato);
            return { salvato: true };
        } catch (errore) {
            if (!attuale()) return { salvato: false };
            if (errore.stato === 409) {
                await rileggiDopoConflitto(attuale, letto =>
                    (eliminazione && errore.messaggioServer && letto.versioneRecord === base.versioneRecord
                        ? errore.messaggioServer : CONFLITTO));
                return { salvato: false, conflitto: true };
            }
            return { salvato: false, campi: errore.campi ?? {}, messaggio: messaggioErrore(errore) };
        } finally {
            if (attuale()) occupa(false);
        }
    };

    const rileggiDopoConflitto = async (attuale, testoPer) => {
        try {
            const letto = await leggiDalServer();
            if (!attuale()) return;
            disegna(letto);
            esito.textContent = testoPer(letto);
        } catch (lettura) {
            if (attuale()) nonLetto('Le figure sono cambiate nel frattempo e non si sono potute rileggere. ' + lettura.message);
        }
    };

    /** Il testo da mostrare per un salvataggio non riuscito: l'errore sul nome se c'è, altrimenti il primo. */
    const testoErrore = ({ campi = {}, messaggio }, indice) =>
        campi[`figure[${indice}].nome`] ?? Object.values(campi)[0] ?? messaggio;

    const cambiaAttiva = async figura => {
        if (inCorso || !stato) return;
        const indice = stato.figure.findIndex(({ id }) => id === figura.id);
        const risultato = await salva(stato.figure.map(voce =>
            (voce.id === figura.id ? { ...voce, attiva: !voce.attiva } : voce)));
        if (!risultato.salvato && !risultato.conflitto) esito.textContent = testoErrore(risultato, indice);
    };

    /**
     * Apre la finestra del nome. Alla conferma {@code salvaNome} prova a salvare: con un errore la finestra resta
     * aperta con l'errore sul nome; con un conflitto si chiude e l'esito lo dice.
     *
     * @returns {Promise<string>} come si è chiusa: «conferma», «elimina» o vuoto
     */
    const chiedi = ({ titolo, azione, nome, eliminabile, schede = 0, salvaNome }) => {
        titoloDialogo.textContent = titolo;
        conferma.textContent = azione;
        elimina.hidden = !eliminabile;
        const avviso = form.querySelector('[data-storico]');
        avviso.hidden = !schede;
        if (schede) {
            const quante = schede === 1 ? 'una scheda già inviata' : schede + ' schede già inviate';
            avviso.textContent = 'Il nuovo nome comparirà anche in ' + quante
                + ', nei file Excel generati e nei totali dei trimestri chiusi. '
                + 'Se cambia la figura, disattiva questa e creane una nuova.';
            dialogo.setAttribute('aria-describedby', avviso.id);
        } else {
            dialogo.removeAttribute('aria-describedby');
        }
        campoNome.value = nome;
        pulisciErroriForm(form);
        dialogo.returnValue = '';
        const invia = async evento => {
            evento.preventDefault();
            if (inCorso) return;
            pulisciErroriForm(form);
            const scritto = pulito(campoNome.value);
            if (!scritto) {
                mostraErroreSuControllo(campoNome, NOME_MANCANTE);
                campoNome.focus();
                return;
            }
            conferma.disabled = true;
            try {
                const errore = await salvaNome(scritto);
                // Un conflitto ha già chiuso la finestra: l'esito sotto l'elenco dice che cosa è cambiato.
                if (!dialogo.open) return;
                if (errore) {
                    mostraErroreSuControllo(campoNome, errore);
                    campoNome.focus();
                } else dialogo.close('conferma');
            } finally {
                conferma.disabled = false;
            }
        };
        const chiudiCon = valore => () => dialogo.close(valore);
        const perElimina = chiudiCon('elimina');
        const perAnnulla = chiudiCon('');
        form.addEventListener('submit', invia);
        elimina.addEventListener('click', perElimina);
        annulla.addEventListener('click', perAnnulla);
        return new Promise(risolvi => {
            dialogo.addEventListener('close', () => {
                form.removeEventListener('submit', invia);
                elimina.removeEventListener('click', perElimina);
                annulla.removeEventListener('click', perAnnulla);
                pulisciErroriForm(form);
                risolvi(dialogo.returnValue);
            }, { once: true });
            dialogo.showModal();
            campoNome.focus();
        });
    };

    /** Il risultato di un salvataggio dalla finestra: null se è andato o se l'ha chiuso un conflitto. */
    const erroreDalSalvataggio = (risultato, indice) => {
        if (risultato.salvato) return null;
        if (risultato.conflitto) {
            dialogo.close('');
            return null;
        }
        return testoErrore(risultato, indice);
    };

    const apriNuova = async () => {
        if (inCorso || !stato) return;
        let aggiunta = null;
        const chiusura = await chiedi({
            titolo: 'Nuova figura professionale', azione: 'Aggiungi', nome: '', eliminabile: false,
            salvaNome: async nome => {
                const figure = [...stato.figure, { nome, attiva: true }];
                const risultato = await salva(figure);
                if (risultato.salvato) aggiunta = nome;
                return erroreDalSalvataggio(risultato, figure.length - 1);
            }
        });
        if (chiusura === 'conferma' && aggiunta) esito.textContent = `Figura aggiunta: ${aggiunta}.`;
        nuova.focus();
    };

    const apriRinomina = async (figura, pulsante) => {
        if (inCorso || !stato) return;
        // L'elenco da cui si è partiti: un'eliminazione confermata vale per questo e per la sua revisione.
        const base = stato;
        const indice = stato.figure.findIndex(({ id }) => id === figura.id);
        const chiusura = await chiedi({
            titolo: 'Rinomina la figura', azione: 'Salva', nome: figura.nome, schede: figura.schede, eliminabile: figura.schede === 0,
            salvaNome: async nome => {
                if (nome === figura.nome) return null;
                const risultato = await salva(stato.figure.map(voce => (voce.id === figura.id ? { ...voce, nome } : voce)));
                if (risultato.salvato) esito.textContent = 'Nome salvato.';
                return erroreDalSalvataggio(risultato, indice);
            }
        });
        if (chiusura === 'elimina') {
            await eliminaFigura(figura, base);
            return;
        }
        (elenco.querySelector(`[data-fuoco="rinomina-${figura.id}"]`) ?? pulsante).focus?.();
    };

    /**
     * Chiede conferma e toglie la figura dall'elenco {@code base}, con la sua revisione. Se mentre si conferma un altro
     * account cambia le figure (anche solo il nome di questa), il server risponde 409 e non si elimina nulla: la
     * conferma valeva per il nome e l'elenco mostrati nella domanda.
     */
    const eliminaFigura = async (figura, base) => {
        const confermata = await confermaOperazione({
            titolo: `Eliminare «${figura.nome}»?`,
            testo: 'Nessuna scheda la usa: sparisce dalle figure che gli operatori possono aggiungere.',
            azione: 'Elimina', pericolo: true
        });
        if (!confermata || !stato) {
            elenco.querySelector(`[data-fuoco="rinomina-${figura.id}"]`)?.focus();
            return;
        }
        const risultato = await salva(base.figure.filter(({ id }) => id !== figura.id), { eliminazione: true, base });
        if (risultato.salvato) esito.textContent = `Figura eliminata: ${figura.nome}.`;
        else if (!risultato.conflitto) esito.textContent = testoErrore(risultato, -1);
        nuova.focus();
    };

    nuova.addEventListener('click', () => void apriNuova());
    riprova.addEventListener('click', () => void leggi());

    // Rilettura dopo un cambio di un altro account del Banco: non durante un salvataggio né con la finestra aperta.
    const rileggi = async ({ automatica } = {}) => {
        if (inCorso || !stato || dialogo.open) return;
        const attuale = turnoAttuale();
        try {
            const letto = await leggiDalServer({ automatica });
            if (attuale() && !inCorso && !dialogo.open) disegna(letto);
        } catch {
            // Resta l'elenco di prima: la prossima apertura lo rilegge.
        }
    };
    seguiImpostazioni(pannello, rileggi, segui);
    await leggiAOgniApertura(pannello, leggi, documento);
}
