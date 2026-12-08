import { avviaAggiornamenti } from './aggiornamenti.js';
import { collegaCentroNotifiche } from './centro-notifiche.js';
import { avviaRichiesteNuove } from './richieste-nuove.js';

// Punto d'ingresso del centro notifiche, caricato dal frammento centro-notifiche in ogni pagina dell'area riservata.
// Apre prima il flusso degli aggiornamenti automatici (#441), poi la campanella; al Banco mostra anche le richieste
// nuove sulla voce «Richieste».
avviaAggiornamenti();
if (collegaCentroNotifiche()?.area === 'banco') avviaRichiesteNuove();
