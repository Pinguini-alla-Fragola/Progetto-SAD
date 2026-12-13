import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';

/** Per quanto resta il «Copiato» sotto l'indirizzo. */
const TEMPO_COPIA = 4000;

/** {@return l'indirizzo dell'API di un collegamento} */
export const indirizzoCollegamento = id => `/api/assistenti/collegamenti/${encodeURIComponent(id)}`;

/**
 * Pagina «Assistenti AI» dell'account: copia dell'indirizzo da dare all'assistente e scollegamento, con conferma,
 * degli assistenti collegati. La riga scollegata sparisce; senza righe compare il testo dell'elenco vuoto.
 *
 * @param {object} [dipendenze] sostituibili nei test
 * @param {ParentNode} [dipendenze.radice] la pagina
 * @param {typeof api} [dipendenze.chiama] chiamata all'API
 * @param {typeof confermaOperazione} [dipendenze.conferma] dialog di conferma
 * @param {{writeText: (testo: string) => Promise<void>}} [dipendenze.appunti] appunti del sistema
 */
export function avviaAssistenti({
    radice = document, chiama = api, conferma = confermaOperazione, appunti = globalThis.navigator?.clipboard
} = {}) {
    collegaCopia(radice, appunti);
    const elenco = radice.querySelector('[data-assistenti-elenco]');
    if (!elenco) return;
    const vuoto = radice.querySelector('[data-assistenti-vuoto]');
    const esito = radice.querySelector('[data-assistenti-esito]');

    elenco.addEventListener('click', async evento => {
        const pulsante = evento.target.closest?.('[data-scollega]');
        if (!pulsante || pulsante.disabled) return;
        const riga = pulsante.closest('[data-collegamento]');
        const nome = pulsante.dataset.nome;
        const scollegare = await conferma({
            titolo: `Scollegare ${nome}?`,
            testo: 'Non potrà più leggere i tuoi dati di lavoro né preparare azioni. Per usarlo di nuovo dovrai ricollegarlo.',
            azione: 'Scollega',
            pericolo: true
        });
        if (!scollegare) return;
        pulsante.disabled = true;
        try {
            await chiama(indirizzoCollegamento(riga.dataset.collegamento), { method: 'DELETE' });
            riga.remove();
            vuoto.hidden = elenco.querySelector('[data-collegamento]') !== null;
            mostraEsito(esito, `${nome} è scollegato.`);
            esito.focus();
        } catch (causa) {
            pulsante.disabled = false;
            mostraEsito(esito, messaggioErrore(causa, { rete: 'Riprova a scollegarlo.' }),
                { errore: true, mostraLogin: causa?.stato === 401 });
        }
    });
}

/** «Copia» mette l'indirizzo negli appunti; se il browser non lo permette, lo seleziona per la copia a mano. */
function collegaCopia(radice, appunti) {
    const pulsante = radice.querySelector('[data-copia-indirizzo]');
    const campo = radice.querySelector('#indirizzo-mcp');
    const esito = radice.querySelector('[data-copia-esito]');
    if (!pulsante || !campo) return;
    let timer = 0;
    pulsante.addEventListener('click', async () => {
        clearTimeout(timer);
        try {
            if (!appunti) throw new Error('Appunti non disponibili');
            await appunti.writeText(campo.value);
            mostraEsito(esito, 'Indirizzo copiato.');
            timer = setTimeout(() => mostraEsito(esito, ''), TEMPO_COPIA);
        } catch {
            campo.focus();
            campo.select();
            mostraEsito(esito, 'Copia non riuscita: l’indirizzo è selezionato, copialo con la tastiera.', { errore: true });
        }
    });
}
