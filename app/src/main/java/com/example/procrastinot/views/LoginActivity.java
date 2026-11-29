package com.example.procrastinot.views;

import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.procrastinot.R;
import com.example.procrastinot.models.Usuario;
import com.example.procrastinot.repositories.UsuarioRepository;
import com.example.procrastinot.security.SesionManager;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Muestra la pantalla de inicio de sesión de Procrastinot.
 *
 * Comprueba que el usuario ingrese un correo y una contraseña.
 * Firebase Authentication verifica el correo y la contraseña.
 * Después, UsuarioRepository obtiene o crea el perfil en SQLite, conservando el ID local utilizado para relacionar las tareas.
 * Si el acceso es correcto, abre PrincipalActivity con el ID local y el nombre del usuario. También permite abrir RegistroActivity.
 */
public class LoginActivity extends AppCompatActivity {

    /** Ejecuta las consultas a SQLite fuera del hilo principal. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();


    /**
     * Carga el formulario, enlaza sus controles y configura las acciones para iniciar sesión o abrir el registro.
     * Los campos vacíos, el correo no registrado y la contraseña incorrecta se indican mediante mensajes en el campo correspondiente.
     *
     * @param savedInstanceState Estado guardado por Android al recrear la pantalla, o null si no existe.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Protege el formulario frente a capturas de pantalla.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_login);

        TextView txtIrARegistro = findViewById(R.id.txtIrARegistro);
        EditText edtEmail = findViewById(R.id.edtEmail);
        EditText edtPassword = findViewById(R.id.edtPassword);
        Button btnLogin = findViewById(R.id.btnIniciarSesionLogin);

        txtIrARegistro.setOnClickListener(v -> {
            Intent intent = new Intent(
                    LoginActivity.this,
                    RegistroActivity.class
            );
            startActivity(intent);
        });

        btnLogin.setOnClickListener(v -> {
            // Normaliza el correo igual que en el registro y conserva la contraseña exactamente como se ingresó.
            String correo = edtEmail.getText().toString().trim().toLowerCase(Locale.ROOT);

            String contrasena = edtPassword.getText().toString();

            if (correo.isEmpty()) {
                edtEmail.setError("Ingresa tu correo");
                edtEmail.requestFocus();
                return;
            }

            if (contrasena.isEmpty()) {
                edtPassword.setError("Ingresa tu contraseña");
                edtPassword.requestFocus();
                return;
            }

            // Evita otro intento mientras se consulta la base de datos
            btnLogin.setEnabled(false);
            txtIrARegistro.setEnabled(false);
            edtEmail.setEnabled(false);
            edtPassword.setEnabled(false);

            FirebaseAuth auth = FirebaseAuth.getInstance();

            // Firebase comprueba el correo y la contraseña.
            auth.signInWithEmailAndPassword(correo, contrasena)
                    .addOnCompleteListener(task -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }

                        if (!task.isSuccessful()) {
                            btnLogin.setEnabled(true);
                            txtIrARegistro.setEnabled(true);
                            edtEmail.setEnabled(true);
                            edtPassword.setEnabled(true);

                            Toast.makeText(LoginActivity.this, "No se pudo iniciar sesión. Revisa tus credenciales y la conexión a internet.", Toast.LENGTH_LONG).show();
                            return;
                        }

                        FirebaseUser usuarioFirebase = task.getResult().getUser();

                        if (usuarioFirebase == null) {
                            auth.signOut();

                            btnLogin.setEnabled(true);
                            txtIrARegistro.setEnabled(true);
                            edtEmail.setEnabled(true);
                            edtPassword.setEnabled(true);

                            Toast.makeText(LoginActivity.this, "No se pudo recuperar el usuario", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        String uid = usuarioFirebase.getUid();
                        String correoFirebase = usuarioFirebase.getEmail();
                        String nombreFirebase = usuarioFirebase.getDisplayName();

                        final String nombre = nombreFirebase == null || nombreFirebase.trim().isEmpty() ? "Usuario" : nombreFirebase.trim();

                        // SQLite sigue trabajando fuera del hilo principal.
                        executor.execute(() -> {
                            UsuarioRepository repository = new UsuarioRepository(getApplicationContext());

                            try {
                                long usuarioId = repository.guardarPerfilFirebase(
                                        uid,
                                        nombre,
                                        correoFirebase
                                );

                                runOnUiThread(() -> {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }

                                    FirebaseUser actual = auth.getCurrentUser();

                                    if (actual == null || !uid.equals(actual.getUid())) {
                                        btnLogin.setEnabled(true);
                                        txtIrARegistro.setEnabled(true);
                                        edtEmail.setEnabled(true);
                                        edtPassword.setEnabled(true);

                                        Toast.makeText(LoginActivity.this, "La sesión cambió. Intenta ingresar nuevamente.", Toast.LENGTH_SHORT).show();
                                        return;
                                    }

                                    // Conserva el ID local que utilizan las tareas.
                                    new SesionManager(LoginActivity.this)
                                            .guardarSesion(usuarioId);

                                    Intent intent = new Intent(
                                            LoginActivity.this,
                                            PrincipalActivity.class
                                    );

                                    intent.putExtra("usuario_id", usuarioId);
                                    intent.putExtra("usuario_nombre", nombre);

                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    );

                                    startActivity(intent);
                                    finish();
                                });

                            } catch (SQLiteException | IllegalArgumentException e) {
                                runOnUiThread(() -> {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }

                                    auth.signOut();
                                    new SesionManager(LoginActivity.this).cerrarSesion();

                                    btnLogin.setEnabled(true);
                                    txtIrARegistro.setEnabled(true);
                                    edtEmail.setEnabled(true);
                                    edtPassword.setEnabled(true);

                                    Toast.makeText(LoginActivity.this, "La autenticación fue correcta, pero no se pudo preparar el perfil local. Intenta nuevamente.", Toast.LENGTH_LONG).show();
                                });

                            } finally {
                                repository.cerrar();
                            }
                        });
                    });
        });




        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main),
                (v, insets) -> {
                    Insets systemBars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars()
                    );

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
     * Deja de aceptar nuevas consultas al destruirse la pantalla.
     * Las operaciones ya enviadas al ejecutor pueden terminar.
     */
    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }
}