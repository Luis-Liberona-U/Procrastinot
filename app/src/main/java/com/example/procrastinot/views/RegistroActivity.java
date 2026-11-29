package com.example.procrastinot.views;

import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.util.Patterns;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.procrastinot.R;
import com.example.procrastinot.repositories.UsuarioRepository;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;



/**
 * Muestra el formulario para crear una cuenta en Procrastinot.
 *
 * Válida los datos ingresados y UsuarioRepository realiza el registro en SQLite. Si se crea la cuenta, cierra esta pantalla para volver al inicio de sesión.
 */
public class RegistroActivity extends AppCompatActivity {

    private EditText edtNombre;
    private EditText edtCorreo;
    private EditText edtContrasena;
    private EditText edtConfirmacion;
    private Button btnCrearCuenta;

    /** Ejecuta las operaciones de SQLite fuera del hilo de la interfaz. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();


    /**
     * Carga el formulario, conecta sus campos y configura el botón de registro.
     *
     * @param savedInstanceState Estado guardado por Android al recrear la pantalla, o null si no existe.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Protege el formulario frente a capturas de pantalla.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_registro);

        edtNombre = findViewById(R.id.edtNombreRegistro);
        edtCorreo = findViewById(R.id.editTextTextEmailAddress);
        edtContrasena = findViewById(R.id.edtContrasena);
        edtConfirmacion = findViewById(R.id.edtContrasenaConfirmar);
        btnCrearCuenta = findViewById(R.id.btnCrearCuentaRegistro);

        btnCrearCuenta.setOnClickListener(v -> registrarCuenta());

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main),
                (v, insets) -> {
                    Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());

                    v.setPadding(
                            systemBars.left,
                            systemBars.top,
                            systemBars.right,
                            systemBars.bottom
                    );

                    return insets;
                }
        );
    }


    /**
     * Válida el formulario, crea la cuenta en Firebase y guarda su perfil local.
     *
     * La contraseña se envía a Firebase Authentication y no se guarda en SQLite.
     */
    private void registrarCuenta() {
        String nombre = edtNombre.getText().toString().trim();
        String correo = edtCorreo.getText().toString().trim().toLowerCase(Locale.ROOT);
        String contrasena = edtContrasena.getText().toString();
        String confirmacion = edtConfirmacion.getText().toString();

        if (nombre.isEmpty()) {
            edtNombre.setError("Ingresa tu nombre");
            edtNombre.requestFocus();
            return;
        }

        if (!Patterns.EMAIL_ADDRESS.matcher(correo).matches()) {
            edtCorreo.setError("Ingresa un correo válido");
            edtCorreo.requestFocus();
            return;
        }

        if (contrasena.length() < 6) {
            edtContrasena.setError("Ingresa al menos seis caracteres");
            edtContrasena.requestFocus();
            return;
        }

        if (!contrasena.equals(confirmacion)) {
            edtConfirmacion.setError("Las contraseñas no coinciden");
            edtConfirmacion.requestFocus();
            return;
        }

        btnCrearCuenta.setEnabled(false);

        FirebaseAuth auth = FirebaseAuth.getInstance();

        auth.createUserWithEmailAndPassword(correo, contrasena)
                .addOnCompleteListener(task -> {
                    if (!task.isSuccessful()) {
                        String mensaje = task.getException()
                                instanceof FirebaseAuthUserCollisionException
                                ? "Este correo ya está registrado" : "No se pudo crear la cuenta. Revisa tu conexión y los requisitos de contraseña de Firebase.";

                        mostrarResultado(mensaje, false);
                        return;
                    }

                    FirebaseUser usuario = task.getResult().getUser();

                    if (usuario == null) {
                        auth.signOut();
                        mostrarResultado("No se pudo recuperar la cuenta creada", false);
                        return;
                    }

                    UserProfileChangeRequest perfil = new UserProfileChangeRequest.Builder().setDisplayName(nombre).build();

                    usuario.updateProfile(perfil)
                            .addOnCompleteListener(perfilTask -> {
                                if (!perfilTask.isSuccessful()) {
                                    auth.signOut();

                                    mostrarResultado("La cuenta se creó, pero no se pudo guardar el nombre. No vuelvas a registrarla.",
                                            false
                                    );
                                    return;
                                }

                                guardarPerfilLocal(usuario.getUid(), nombre, correo);
                            });
                });
    }

    /**
     * Actualiza la interfaz con el resultado del registro.
     *
     * Vuelve al hilo principal para habilitar el botón y mostrar el mensaje, siempre que la pantalla siga disponible. Si el registro fue exitoso, cierra el formulario.
     *
     * @param mensaje Texto que se mostrará al usuario.
     * @param creada true si se creó la cuenta, false en caso contrario.
     */
    private void mostrarResultado(String mensaje, boolean creada) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }

            btnCrearCuenta.setEnabled(true);

            Toast.makeText(
                    RegistroActivity.this, mensaje, Toast.LENGTH_SHORT).show();

            if (creada) {
                finish();
            }
        });
    }

    /**
     * Guarda el perfil de Firebase en SQLite fuera del hilo principal.
     *
     * @param uid Identificador de la cuenta creada en Firebase.
     * @param nombre Nombre del usuario.
     * @param correo Correo electrónico de la cuenta.
     */
    private void guardarPerfilLocal(String uid, String nombre, String correo) {
        // El guardado puede terminar aunque Android destruya esta pantalla.
        new Thread(() -> {
            UsuarioRepository repository = new UsuarioRepository(getApplicationContext());

            String mensaje;

            try {
                repository.guardarPerfilFirebase(uid, nombre, correo);
                mensaje = "Cuenta creada correctamente";
            } catch (SQLiteException | IllegalArgumentException e) {
                android.util.Log.e("Registro", "No se pudo guardar el perfil local", e);

                mensaje = "La cuenta se creó en Firebase, pero falló el perfil local. Podrás recuperarlo al iniciar sesión.";
            } finally {
                repository.cerrar();
            }

            // Mantiene el flujo actual: después del registro vuelve al login.
            FirebaseAuth.getInstance().signOut();

            // La cuenta ya existe en Firebase, incluso si falló SQLite.
            mostrarResultado(mensaje, true);
        }).start();
    }


    /**
     * Deja de aceptar nuevas operaciones cuando se destruye la pantalla.
     * Las operaciones ya enviadas al ejecutor pueden terminar.
     */
    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }
}