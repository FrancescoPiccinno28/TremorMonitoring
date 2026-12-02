# Progetto funzionante per lo smarwatch tramite BLE

logica generale:

vengono inviati pacchetti singoli (snapshot) di tipo json contenenti:

{
    batchId = int,
    timestamp="string",
    accelerometer=[],
    giroscope=[]
}

dopo 400 invii (numero deciso in funzione dei batch che riesce ad analizzare il machine learning), il batchId 
viene incrementato.

durante la connessione, prima si connette al raspberry, cercando gli advertisment e service UUID pubblicati da questo,
poi inizia l'invio. Se la connessione fallisce, riprova a connettersi all'infinito, se riesce, riparte l'invio.


L'invio degli snapshot 'aspetta' la risposta, il callback del protocollo per vedere se è andato a buon fine e poi manda
il successivo