package com.example.procrastinot.repositories;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.procrastinot.database.ProcrastinotContract.Tareas;
import com.example.procrastinot.database.ProcrastinotContract.TareaDias;
import com.example.procrastinot.database.ProcrastinotDbHelper;
import com.example.procrastinot.models.Tarea;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Arrays;

/**
 * Gestiona la configuración de las tareas y sus días de repetición en SQLite.
 *
 * Esta clase permite crear, consultar, modificar, activar, desactivar y eliminar las tareas de un usuario.
 *
 * Las realizaciones y sus fotografías se administran por separado mediante RegistroTareaRepository.
 */
public class TareaRepository {
    private final ProcrastinotDbHelper helper;

    public TareaRepository(Context context) {
        helper = new ProcrastinotDbHelper(context);
    }



    /**
     * Crea una tarea activa y no eliminada, junto con sus días semanales.
     *
     * La validación de días se aplica únicamente a DIAS_SEMANA.
     * Las demás restricciones se comprueban mediante el esquema de SQLite.
     *
     * @param usuarioId ID del usuario propietario de la tarea.
     * @param nombre Nombre de la tarea.
     * @param descripcion Descripción opcional.
     * @param hora Hora de inicio, entre 0 y 23.
     * @param minuto Minuto de inicio, entre 0 y 59.
     * @param repeticion Tipo: UNA_VEZ, DIARIA o DIAS_SEMANA.
     * @param fechaUnica Fecha yyyy-MM-dd, obligatoria para UNA_VEZ.
     * @param duracionMinutos Duración estimada, mayor que cero.
     * @param dias Siete posiciones de lunes a domingo; true indica selección. Este se ignora cuando la repetición no es semanal.
     * @return ID asignado a la tarea creada.
     * @throws IllegalArgumentException Si la repetición es semanal y los días no tienen siete posiciones o no hay ninguno seleccionado.
     * @throws android.database.sqlite.SQLiteException
     *         Sí falla el acceso a SQLite o alguna inserción.
     */
    public long crearTarea(
            long usuarioId,
            String nombre,
            String descripcion,
            int hora,
            int minuto,
            String repeticion,
            String fechaUnica,
            int duracionMinutos,
            boolean[] dias
    ) {
        SQLiteDatabase db = helper.getWritableDatabase();

        db.beginTransaction();

        try {
            ContentValues valores = new ContentValues();

            valores.put(Tareas.COLUMN_SYNC_PENDIENTE, 1);

            valores.put(Tareas.COLUMN_USUARIO_ID, usuarioId);
            valores.put(Tareas.COLUMN_NOMBRE, nombre);
            valores.put(Tareas.COLUMN_DESCRIPCION, descripcion);
            valores.put(Tareas.COLUMN_HORA_INICIO, hora);
            valores.put(Tareas.COLUMN_MINUTO_INICIO, minuto);
            valores.put(Tareas.COLUMN_REPETICION, repeticion);
            valores.put(Tareas.COLUMN_FECHA_UNICA, fechaUnica);
            valores.put(Tareas.COLUMN_DURACION, duracionMinutos);
            valores.put(Tareas.COLUMN_ACTIVA, 1);
            valores.put(Tareas.COLUMN_ELIMINADA, 0);

            long tareaId = db.insertOrThrow(
                    Tareas.TABLE_NAME,
                    null,
                    valores
            );

            if (Tarea.DIAS_SEMANA.equals(repeticion)) {
                if (dias == null || dias.length != 7) {
                    throw new IllegalArgumentException("Debes proporcionar los siete días");
                }

                boolean hayDia = false;

                for (int i = 0; i < dias.length; i++) {
                    if (dias[i]) {
                        hayDia = true;

                        ContentValues valoresDia = new ContentValues();

                        valoresDia.put(
                                TareaDias.COLUMN_TAREA_ID,
                                tareaId
                        );

                        valoresDia.put(
                                TareaDias.COLUMN_DIA_SEMANA,
                                i + 1
                        );

                        db.insertOrThrow(
                                TareaDias.TABLE_NAME,
                                null,
                                valoresDia
                        );
                    }
                }

                if (!hayDia) {
                    throw new IllegalArgumentException("Selecciona al menos un día");
                }
            }

            db.setTransactionSuccessful();

            return tareaId;

        } finally {
            db.endTransaction();
        }
    }

    /**
     * Consulta las tareas no eliminadas del usuario.
     *
     * @param usuarioId Identificador local del propietario.
     * @return Tareas ordenadas por hora, minuto e ID.
     * @throws android.database.sqlite.SQLiteException Si falla la consulta.
     */
    public List<Tarea> listarPorUsuario(long usuarioId) {
        return consultarTareas(usuarioId, false);
    }

    /**
     * Consulta los cambios locales pendientes de sincronizar.
     *
     * Incluye las eliminaciones lógicas.
     *
     * @param usuarioId Identificador local del propietario.
     * @return Tareas pendientes con sus datos y días seleccionados.
     * @throws android.database.sqlite.SQLiteException Si falla la consulta.
     */
    public List<Tarea> listarPendientes(long usuarioId) {
        return consultarTareas(usuarioId, true);
    }


    /**
     * Consulta tareas para mostrarlas o sincronizarlas.
     *
     * @param usuarioId Identificador local del propietario.
     * @param soloPendientes true para incluir únicamente tareas pendientes, incluso las eliminadas y false para listar las tareas no eliminadas.
     * @return Lista de tareas que cumplen el filtro.
     * @throws android.database.sqlite.SQLiteException Si falla la consulta.
     */
    private List<Tarea> consultarTareas(long usuarioId, boolean soloPendientes)  {
        SQLiteDatabase db = helper.getReadableDatabase();

        List<Tarea> tareas = new ArrayList<>();

        String filtro = Tareas.COLUMN_USUARIO_ID + " = ? AND "
                + (soloPendientes
                ? Tareas.COLUMN_SYNC_PENDIENTE + " = 1" : Tareas.COLUMN_ELIMINADA + " = 0");

        String[] argumentos = {
                String.valueOf(usuarioId)
        };

        String orden = Tareas.COLUMN_HORA_INICIO + " ASC, "
                + Tareas.COLUMN_MINUTO_INICIO + " ASC, "
                + Tareas._ID + " ASC";

        // El Cursor se cierra automáticamente al salir del bloque.
        try (Cursor cursor = db.query(
                Tareas.TABLE_NAME,
                null,
                filtro,
                argumentos,
                null,
                null,
                orden
        )) {
            while (cursor.moveToNext()) {

                // Convierte cada fila de SQLite en un objeto Tarea.
                Tarea tarea = new Tarea();

                tarea.setFirebaseId(cursor.getString(
                        cursor.getColumnIndexOrThrow(Tareas.COLUMN_FIREBASE_ID)
                ));

                tarea.setId(cursor.getLong(
                        cursor.getColumnIndexOrThrow(Tareas._ID)
                ));

                tarea.setUsuarioId(cursor.getLong(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_USUARIO_ID
                        )
                ));

                tarea.setNombre(cursor.getString(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_NOMBRE
                        )
                ));

                tarea.setDescripcion(cursor.getString(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_DESCRIPCION
                        )
                ));

                tarea.setHoraInicio(cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_HORA_INICIO
                        )
                ));

                tarea.setMinutoInicio(cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_MINUTO_INICIO
                        )
                ));

                tarea.setRepeticion(cursor.getString(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_REPETICION
                        )
                ));

                tarea.setFechaUnica(cursor.getString(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_FECHA_UNICA
                        )
                ));

                tarea.setDuracionMinutos(cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_DURACION
                        )
                ));

                tarea.setActiva(cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_ACTIVA
                        )
                ) == 1);

                tarea.setEliminada(cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                                Tareas.COLUMN_ELIMINADA
                        )
                ) == 1);

                if (Tarea.DIAS_SEMANA.equals(tarea.getRepeticion())) {
                    tarea.setDias(
                            consultarDias(db, tarea.getId())
                    );
                }

                tareas.add(tarea);
            }
        }

        return tareas;
    }

    /**
     * Activa o desactiva una tarea no eliminada del usuario.
     *
     * Modifica únicamente el campo activa, conservando la configuración de la tarea y sus registros de realización o historial.
     *
     * @param tareaId ID de la tarea que se modificará.
     * @param usuarioId ID del usuario propietario.
     * @param activa true para activar; false para desactivar.
     * @return true si SQLite actualizó una fila y false si no encontró una tarea que cumpliera el filtro.
     * @throws android.database.sqlite.SQLiteException
     *         Sí falla el acceso o la actualización en SQLite.
     */
    public boolean cambiarEstado(
            long tareaId,
            long usuarioId,
            boolean activa
    ) {
        SQLiteDatabase db = helper.getWritableDatabase();

        ContentValues valores = new ContentValues();
        valores.put(Tareas.COLUMN_ACTIVA, activa ? 1 : 0);

        valores.put(Tareas.COLUMN_SYNC_PENDIENTE, 1);

        String filtro = Tareas._ID + " = ? AND "
                + Tareas.COLUMN_USUARIO_ID + " = ? AND "
                + Tareas.COLUMN_ELIMINADA + " = 0";

        String[] argumentos = {
                String.valueOf(tareaId),
                String.valueOf(usuarioId)
        };

        int filas = db.update(
                Tareas.TABLE_NAME,
                valores,
                filtro,
                argumentos
        );

        return filas == 1;
    }

    /**
     * Elimina lógicamente una tarea del usuario indicado.
     *
     * Marca eliminada como 1 y activa como 0. Conserva la fila, sus días de repetición y los registros históricos asociados.
     *
     * @param tareaId ID de la tarea que se eliminará lógicamente.
     * @param usuarioId ID del usuario propietario.
     * @return true si se actualizó una fila y false si la tarea no existe, pertenece a otro usuario o ya estaba eliminada.
     * @throws android.database.sqlite.SQLiteException
     *         Sí falla el acceso o la actualización en SQLite.
     */
    public boolean eliminarTarea(
            long tareaId,
            long usuarioId
    ) {
        SQLiteDatabase db = helper.getWritableDatabase();

        ContentValues valores = new ContentValues();

        valores.put(Tareas.COLUMN_SYNC_PENDIENTE, 1);

        valores.put(Tareas.COLUMN_ELIMINADA, 1);
        valores.put(Tareas.COLUMN_ACTIVA, 0);

        String filtro = Tareas._ID + " = ? AND "
                + Tareas.COLUMN_USUARIO_ID + " = ? AND "
                + Tareas.COLUMN_ELIMINADA + " = 0";

        String[] argumentos = {
                String.valueOf(tareaId),
                String.valueOf(usuarioId)
        };

        int filas = db.update(
                Tareas.TABLE_NAME,
                valores,
                filtro,
                argumentos
        );

        return filas == 1;
    }

    /**
     * Recupera los días semanales asociados a una tarea.
     *
     * @param db Conexión abierta utilizada para realizar la consulta.
     * @param tareaId ID de la tarea cuyos días se consultan.
     * @return Arreglo de siete posiciones, de lunes a domingo, con true en los días guardados y false en los demás.
     * @throws android.database.sqlite.SQLiteException
     *         Sí falla la consulta de los días.
     */
    private boolean[] consultarDias(
            SQLiteDatabase db,
            long tareaId
    ) {
        boolean[] dias = new boolean[7];

        try (Cursor cursor = db.query(
                TareaDias.TABLE_NAME,
                new String[]{TareaDias.COLUMN_DIA_SEMANA},
                TareaDias.COLUMN_TAREA_ID + " = ?",
                new String[]{String.valueOf(tareaId)},
                null,
                null,
                TareaDias.COLUMN_DIA_SEMANA + " ASC"
        )) {
            while (cursor.moveToNext()) {
                int dia = cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                                TareaDias.COLUMN_DIA_SEMANA
                        )
                );

                if (dia >= 1 && dia <= 7) {
                    dias[dia - 1] = true;
                }
            }
        }

        return dias;
    }

    /**
     * Consulta una tarea no eliminada por su ID y propietario.
     *
     * Permite recuperar tareas activas o desactivadas.
     * Si su repetición es semanal, también captura sus días seleccionados.
     *
     * @param tareaId ID de la tarea que se desea recuperar.
     * @param usuarioId ID del usuario propietario.
     * @return Tarea encontrada, o null si no cumple el filtro.
     * @throws android.database.sqlite.SQLiteException
     *         Si falla el acceso o la consulta a SQLite.
     */
    public Tarea obtenerPorId(long tareaId, long usuarioId) {
        SQLiteDatabase db = helper.getReadableDatabase();

        String filtro = Tareas._ID + " = ? AND "
                + Tareas.COLUMN_USUARIO_ID + " = ? AND "
                + Tareas.COLUMN_ELIMINADA + " = 0";

        String[] argumentos = {
                String.valueOf(tareaId),
                String.valueOf(usuarioId)
        };

        try (Cursor cursor = db.query(
                Tareas.TABLE_NAME,
                null,
                filtro,
                argumentos,
                null,
                null,
                null
        )) {
            if (!cursor.moveToFirst()) {
                return null;
            }

            Tarea tarea = new Tarea();

            tarea.setFirebaseId(cursor.getString(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_FIREBASE_ID)
            ));

            tarea.setId(tareaId);
            tarea.setUsuarioId(usuarioId);

            tarea.setNombre(cursor.getString(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_NOMBRE)
            ));

            tarea.setDescripcion(cursor.getString(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_DESCRIPCION)
            ));

            tarea.setHoraInicio(cursor.getInt(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_HORA_INICIO)
            ));

            tarea.setMinutoInicio(cursor.getInt(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_MINUTO_INICIO)
            ));

            tarea.setRepeticion(cursor.getString(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_REPETICION)
            ));

            tarea.setFechaUnica(cursor.getString(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_FECHA_UNICA)
            ));

            tarea.setDuracionMinutos(cursor.getInt(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_DURACION)
            ));

            tarea.setActiva(cursor.getInt(
                    cursor.getColumnIndexOrThrow(Tareas.COLUMN_ACTIVA)
            ) == 1);

            if (Tarea.DIAS_SEMANA.equals(tarea.getRepeticion())) {
                tarea.setDias(consultarDias(db, tareaId));
            }

            return tarea;
        }
    }

    /**
     * Actualiza la configuración de una tarea y reemplaza sus días semanales.
     *
     * Mantiene el propietario, el estado de activación y los registros históricos. La tarea debe pertenecer al usuario y no estar eliminada.
     *
     * Utiliza una transacción para actualizar los datos, quitar los días anteriores y guardar los nuevos. Si falla, se revierten los cambios.
     *
     * @param tareaId ID de la tarea que se modificará.
     * @param usuarioId ID del usuario propietario.
     * @param nombre Nuevo nombre de la tarea.
     * @param descripcion Nueva descripción opcional.
     * @param hora Nueva hora de inicio, entre 0 y 23.
     * @param minuto Nuevo minuto de inicio, entre 0 y 59.
     * @param repeticion Tipo: UNA_VEZ, DIARIA o DIAS_SEMANA.
     * @param fechaUnica Fecha yyyy-MM-dd, obligatoria para UNA_VEZ.
     * @param duracionMinutos Duración estimada, mayor que cero.
     * @param dias Siete posiciones de lunes a domingo; true indica selección. Se ignora cuando la repetición no es semanal.
     * @return true si se actualizó la tarea y su configuración de díasy false si ninguna tarea cumplió el filtro.
     * @throws IllegalArgumentException Si la repetición es semanal y los días no tienen siete posiciones o no hay ninguno seleccionado.
     * @throws android.database.sqlite.SQLiteException
     *         Sí falla el acceso o alguna operación en SQLite.
     */
    public boolean actualizarTarea(
            long tareaId,
            long usuarioId,
            String nombre,
            String descripcion,
            int hora,
            int minuto,
            String repeticion,
            String fechaUnica,
            int duracionMinutos,
            boolean[] dias
    ) {
        // Validamos los días antes de modificar la base.
        if (Tarea.DIAS_SEMANA.equals(repeticion)) {
            if (dias == null || dias.length != 7) {
                throw new IllegalArgumentException(
                        "Debes proporcionar los siete días"
                );
            }

            boolean hayDia = false;

            for (boolean seleccionado : dias) {
                if (seleccionado) {
                    hayDia = true;
                    break;
                }
            }

            if (!hayDia) {
                throw new IllegalArgumentException(
                        "Selecciona al menos un día"
                );
            }
        }

        SQLiteDatabase db = helper.getWritableDatabase();

        db.beginTransaction();

        try {
            ContentValues valores = new ContentValues();

            valores.put(Tareas.COLUMN_SYNC_PENDIENTE, 1);

            valores.put(Tareas.COLUMN_NOMBRE, nombre);
            valores.put(Tareas.COLUMN_DESCRIPCION, descripcion);
            valores.put(Tareas.COLUMN_HORA_INICIO, hora);
            valores.put(Tareas.COLUMN_MINUTO_INICIO, minuto);
            valores.put(Tareas.COLUMN_REPETICION, repeticion);
            valores.put(Tareas.COLUMN_FECHA_UNICA, fechaUnica);
            valores.put(Tareas.COLUMN_DURACION, duracionMinutos);

            String filtro = Tareas._ID + " = ? AND "
                    + Tareas.COLUMN_USUARIO_ID + " = ? AND "
                    + Tareas.COLUMN_ELIMINADA + " = 0";

            String[] argumentos = {
                    String.valueOf(tareaId),
                    String.valueOf(usuarioId)
            };

            int filas = db.update(
                    Tareas.TABLE_NAME,
                    valores,
                    filtro,
                    argumentos
            );

            if (filas != 1) {
                return false;
            }

            db.delete(
                    TareaDias.TABLE_NAME,
                    TareaDias.COLUMN_TAREA_ID + " = ?",
                    new String[]{String.valueOf(tareaId)}
            );

            // Guardamos la nueva configuración, si es semanal.
            if (Tarea.DIAS_SEMANA.equals(repeticion)) {
                for (int i = 0; i < dias.length; i++) {
                    if (dias[i]) {
                        ContentValues valoresDia = new ContentValues();

                        valoresDia.put(TareaDias.COLUMN_TAREA_ID, tareaId);
                        valoresDia.put(TareaDias.COLUMN_DIA_SEMANA, i + 1);

                        db.insertOrThrow(
                                TareaDias.TABLE_NAME,
                                null,
                                valoresDia
                        );
                    }
                }
            }

            db.setTransactionSuccessful();

            return true;

        } finally {
            db.endTransaction();
        }
    }

    /**
     * Asocia una tarea local con su identificador en Firebase.
     *
     * Solo permite asignarlo si aún no existe o confirmar el mismo valor.
     *
     * @param tareaId Identificador de la tarea en SQLite.
     * @param usuarioId Identificador local del propietario.
     * @param firebaseId Identificador generado para la tarea en Firebase.
     * @return true si se encontró y actualizó la tarea; false si no cumple las condiciones.
     * @throws IllegalArgumentException Si el identificador remoto es null o está vacío.
     * @throws android.database.sqlite.SQLiteException falla el acceso o la actualización en SQLite.
     */
    public boolean asignarFirebaseId(
            long tareaId,
            long usuarioId,
            String firebaseId
    ) {
        if (firebaseId == null || firebaseId.trim().isEmpty()) {

            throw new IllegalArgumentException("El identificador de Firebase es obligatorio");
        }

        SQLiteDatabase db = helper.getWritableDatabase();

        ContentValues valores = new ContentValues();
        valores.put(Tareas.COLUMN_FIREBASE_ID, firebaseId);

        String filtro = Tareas._ID + " = ? AND "
                + Tareas.COLUMN_USUARIO_ID + " = ? AND ("
                + Tareas.COLUMN_FIREBASE_ID + " IS NULL OR "
                + Tareas.COLUMN_FIREBASE_ID + " = ?)";

        String[] argumentos = {
                String.valueOf(tareaId),
                String.valueOf(usuarioId),
                firebaseId
        };

        return db.update(
                Tareas.TABLE_NAME,
                valores,
                filtro,
                argumentos
        ) == 1;
    }


    /**
     * Confirma el envío si la tarea local conserva los datos enviados.
     *
     * Compara los campos y los días dentro de una transacción.
     * Si hubo cambios posteriores, mantiene la marca pendiente.
     * Incluye tareas eliminadas lógicamente.
     *
     * @param enviada Copia de la tarea enviada a Firebase.
     * @return true si confirmó el envío; false si la tarea no existe o sus datos cambiaron.
     * @throws IllegalArgumentException Si la tarea recibida es null.
     * @throws android.database.sqlite.SQLiteException Si falla la consulta o actualización local.
     */
    public boolean confirmarEnvio(Tarea enviada) {
        if (enviada == null) {
            throw new IllegalArgumentException("La tarea es obligatoria");
        }

        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();

        try {
            String filtro = Tareas._ID + " = ? AND " + Tareas.COLUMN_USUARIO_ID + " = ?";

            String[] argumentos = {
                    String.valueOf(enviada.getId()),
                    String.valueOf(enviada.getUsuarioId())
            };

            try (Cursor cursor = db.query(
                    Tareas.TABLE_NAME,
                    null,
                    filtro,
                    argumentos,
                    null,
                    null,
                    null
            )) {
                if (!cursor.moveToFirst()) {
                    return false;
                }

                boolean mismosDatos =
                        Objects.equals(enviada.getFirebaseId(),
                                cursor.getString(cursor.getColumnIndexOrThrow(Tareas.COLUMN_FIREBASE_ID)))
                                && Objects.equals(enviada.getNombre(),
                                cursor.getString(cursor.getColumnIndexOrThrow(Tareas.COLUMN_NOMBRE)))
                                && Objects.equals(enviada.getDescripcion(),
                                cursor.getString(cursor.getColumnIndexOrThrow(Tareas.COLUMN_DESCRIPCION)))
                                && enviada.getHoraInicio()
                                == cursor.getInt(cursor.getColumnIndexOrThrow(Tareas.COLUMN_HORA_INICIO))
                                && enviada.getMinutoInicio()
                                == cursor.getInt(cursor.getColumnIndexOrThrow(Tareas.COLUMN_MINUTO_INICIO))
                                && Objects.equals(enviada.getRepeticion(),
                                cursor.getString(cursor.getColumnIndexOrThrow(Tareas.COLUMN_REPETICION)))
                                && Objects.equals(enviada.getFechaUnica(),
                                cursor.getString(cursor.getColumnIndexOrThrow(Tareas.COLUMN_FECHA_UNICA)))
                                && enviada.getDuracionMinutos()
                                == cursor.getInt(cursor.getColumnIndexOrThrow(Tareas.COLUMN_DURACION))
                                && enviada.isActiva()
                                == (cursor.getInt(cursor.getColumnIndexOrThrow(Tareas.COLUMN_ACTIVA)) == 1)
                                && enviada.isEliminada()
                                == (cursor.getInt(cursor.getColumnIndexOrThrow(Tareas.COLUMN_ELIMINADA)) == 1);

                if (!mismosDatos) {
                    return false;
                }
            }

            if (Tarea.DIAS_SEMANA.equals(enviada.getRepeticion())
                    && !Arrays.equals(
                    enviada.getDias(),
                    consultarDias(db, enviada.getId())
            )) {
                return false;
            }

            ContentValues valores = new ContentValues();
            valores.put(Tareas.COLUMN_SYNC_PENDIENTE, 0);

            int filas = db.update(
                    Tareas.TABLE_NAME,
                    valores,
                    filtro,
                    argumentos
            );

            db.setTransactionSuccessful();
            return filas == 1;

        } finally {
            db.endTransaction();
        }
    }


    /**
     * Guarda en SQLite una tarea recibida desde Firebase.
     *
     * Conserva el ID local y los registros históricos si la tarea ya existe.
     * No sobrescribe tareas con cambios locales pendientes.
     * Actualiza la configuración y los días en una misma transacción.
     *
     * Debe ejecutarse fuera del hilo principal.
     *
     * @param usuarioId Identificador local del propietario.
     * @param remota Tarea recibida con su identificador de Firebase.
     * @return ID local de la tarea, o -1 si se omitió por cambios pendientes.
     * @throws IllegalArgumentException Si faltan datos obligatorios o la selección semanal no contiene ningún día.
     * @throws android.database.sqlite.SQLiteException falla la consulta, inserción o actualización.
     */
    public long guardarDesdeFirebase(long usuarioId, Tarea remota) {
        if (usuarioId <= 0
                || remota == null
                || remota.getFirebaseId() == null
                || remota.getFirebaseId().trim().isEmpty()
                || remota.getNombre() == null
                || remota.getNombre().trim().isEmpty()) {

            throw new IllegalArgumentException("Los datos de la tarea recibida no son válidos");
        }

        boolean[] dias = remota.getDias();

        if (Tarea.DIAS_SEMANA.equals(remota.getRepeticion())) {
            boolean hayDia = false;

            for (boolean seleccionado : dias) {
                if (seleccionado) {
                    hayDia = true;
                    break;
                }
            }

            if (!hayDia) {
                throw new IllegalArgumentException("La tarea semanal debe tener algún día seleccionado");
            }
        }

        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();

        try {
            long idLocal = -1;

            String filtro = Tareas.COLUMN_USUARIO_ID + " = ? AND " + Tareas.COLUMN_FIREBASE_ID + " = ?";

            String[] argumentos = {
                    String.valueOf(usuarioId),
                    remota.getFirebaseId()
            };

            // Incluye también las tareas eliminadas lógicamente.
            try (Cursor cursor = db.query(
                    Tareas.TABLE_NAME,
                    new String[]{
                            Tareas._ID,
                            Tareas.COLUMN_SYNC_PENDIENTE
                    },
                    filtro,
                    argumentos,
                    null,
                    null,
                    null
            )) {
                if (cursor.moveToFirst()) {
                    if (cursor.getInt(cursor.getColumnIndexOrThrow(
                            Tareas.COLUMN_SYNC_PENDIENTE
                    )) == 1) {
                        return -1;
                    }

                    idLocal = cursor.getLong(cursor.getColumnIndexOrThrow(Tareas._ID));
                }
            }

            ContentValues valores = new ContentValues();
            valores.put(Tareas.COLUMN_USUARIO_ID, usuarioId);
            valores.put(Tareas.COLUMN_FIREBASE_ID, remota.getFirebaseId());
            valores.put(Tareas.COLUMN_NOMBRE, remota.getNombre());
            valores.put(Tareas.COLUMN_DESCRIPCION, remota.getDescripcion());
            valores.put(Tareas.COLUMN_HORA_INICIO, remota.getHoraInicio());
            valores.put(Tareas.COLUMN_MINUTO_INICIO, remota.getMinutoInicio());
            valores.put(Tareas.COLUMN_REPETICION, remota.getRepeticion());
            valores.put(Tareas.COLUMN_FECHA_UNICA, remota.getFechaUnica());
            valores.put(Tareas.COLUMN_DURACION, remota.getDuracionMinutos());

            valores.put(
                    Tareas.COLUMN_ACTIVA,
                    !remota.isEliminada() && remota.isActiva() ? 1 : 0
            );

            valores.put(
                    Tareas.COLUMN_ELIMINADA,
                    remota.isEliminada() ? 1 : 0
            );

            // Los datos recibidos no necesitan volver a enviarse.
            valores.put(Tareas.COLUMN_SYNC_PENDIENTE, 0);

            if (idLocal == -1) {
                idLocal = db.insertOrThrow(
                        Tareas.TABLE_NAME,
                        null,
                        valores
                );
            } else {
                // Actualiza la fila existente sin borrarla.
                db.update(
                        Tareas.TABLE_NAME,
                        valores,
                        filtro,
                        argumentos
                );
            }

            db.delete(
                    TareaDias.TABLE_NAME,
                    TareaDias.COLUMN_TAREA_ID + " = ?",
                    new String[]{String.valueOf(idLocal)}
            );

            if (Tarea.DIAS_SEMANA.equals(remota.getRepeticion())) {
                for (int i = 0; i < dias.length; i++) {
                    if (dias[i]) {
                        ContentValues valoresDia = new ContentValues();
                        valoresDia.put(TareaDias.COLUMN_TAREA_ID, idLocal);
                        valoresDia.put(TareaDias.COLUMN_DIA_SEMANA, i + 1);

                        db.insertOrThrow(
                                TareaDias.TABLE_NAME,
                                null,
                                valoresDia
                        );
                    }
                }
            }

            db.setTransactionSuccessful();
            return idLocal;

        } finally {
            db.endTransaction();
        }
    }
    /**
     * Cierra el Helper y libera la conexión que administra.
     *
     * Debe llamarse cuando hayan terminado las operaciones del repositorio.
     */
    public void cerrar() {
        helper.close();
    }
}