package com.example.procrastinot.repositories;

import com.example.procrastinot.models.Tarea;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Guarda la configuración de tareas en Firebase Realtime Database.
 *
 * Cada cuenta dispone de sus tareas en usuarios uid tareas.
 * La asociación con los identificadores locales se administra en SQLite.
 */
public class TareaFirebaseRepository {

    private final String firebaseUid;
    private final DatabaseReference tareas;

    /**
     * Inicializa la referencia de tareas de la cuenta indicada.
     *
     * @param firebaseUid UID del propietario en Firebase Authentication.
     * @throws IllegalArgumentException Si el UID es null o está vacío.
     * @throws IllegalStateException Si la cuenta no coincide con la sesión.
     */
    public TareaFirebaseRepository(String firebaseUid) {
        if (firebaseUid == null || firebaseUid.trim().isEmpty()) {

            throw new IllegalArgumentException("El UID es obligatorio");
        }

        this.firebaseUid = firebaseUid;
        comprobarSesion();

        tareas = FirebaseDatabase.getInstance()
                .getReference("usuarios")
                .child(firebaseUid)
                .child("tareas");
    }

    /**
     * Genera un identificador sin guardar todavía la tarea en la nube.
     *
     * Debe guardarse en SQLite antes de enviar la tarea y reutilizarse en los siguientes intentos para evitar duplicados.
     *
     * @return Identificador generado por Firebase.
     * @throws IllegalStateException Si no hay una sesión coincidente o no se puede generar el identificador.
     */
    public String generarId() {
        comprobarSesion();

        String id = tareas.push().getKey();

        if (id == null) {

            throw new IllegalStateException("No se pudo generar el identificador de la tarea");
        }

        return id;
    }

    /**
     * Guarda o reemplaza la configuración remota de una tarea.
     *
     * No envía los identificadores numéricos de SQLite.
     * El resultado remoto se consulta mediante la Task devuelta.
     *
     * @param tarea Tarea con su identificador de Firebase asignado.
     * @return Operación asíncrona para observar el éxito o el fallo.
     * @throws IllegalArgumentException Si la tarea o su identificador remoto no son válidos.
     * @throws IllegalStateException Si la sesión no coincide.
     */
    public Task<Void> guardarTarea(Tarea tarea) {
        comprobarSesion();

        if (tarea == null || tarea.getFirebaseId() == null || tarea.getFirebaseId().trim().isEmpty()) {

            throw new IllegalArgumentException("La tarea necesita un identificador de Firebase");
        }

        Map<String, Object> datos = new HashMap<>();
        datos.put("nombre", tarea.getNombre());
        datos.put("descripcion", tarea.getDescripcion());
        datos.put("horaInicio", tarea.getHoraInicio());
        datos.put("minutoInicio", tarea.getMinutoInicio());
        datos.put("repeticion", tarea.getRepeticion());
        datos.put("fechaUnica", tarea.getFechaUnica());
        datos.put("duracionMinutos", tarea.getDuracionMinutos());
        datos.put("activa", tarea.isActiva());
        datos.put("eliminada", tarea.isEliminada());

        // Firebase recibe una lista en lugar del arreglo boolean[].
        List<Boolean> dias = new ArrayList<>();

        for (boolean seleccionado : tarea.getDias()) {
            dias.add(seleccionado);
        }

        datos.put("dias", dias);

        return tareas.child(tarea.getFirebaseId()).setValue(datos);
    }

    /**
     * Comprueba que la sesión pertenece al propietario del repositorio.
     *
     * @throws IllegalStateException Si no hay una sesión coincidente.
     */
    private void comprobarSesion() {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();

        if (usuario == null || !firebaseUid.equals(usuario.getUid())) {

            throw new IllegalStateException("La cuenta no coincide con la sesión activa");
        }
    }
}