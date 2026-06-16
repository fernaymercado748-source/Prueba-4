package com.example

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      MyApplicationTheme {
        FlashlightAppScreen(activity = this)
      }
    }
  }

  // Permite forzar el brillo de pantalla al 100% cuando se activa el Modo Pantalla
  fun setScreenBrightness(brightness: Float) {
    try {
      val layoutParams = window.attributes
      layoutParams.screenBrightness = brightness
      window.attributes = layoutParams
    } catch (e: Exception) {
      // Ignorar de forma segura si falla
    }
  }
}

class FlashlightViewModel(context: Context) : ViewModel() {
  private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

  var targetCameraId by mutableStateOf<String?>(null)
    private set

  var isFlashAvailable by mutableStateOf(false)
    private set

  var supportsStrengthLevel by mutableStateOf(false)
    private set

  var maxStrengthLevel by mutableStateOf(1)
    private set

  var isTorchOn by mutableStateOf(false)
    private set

  var strengthLevel by mutableStateOf(1)
    private set

  var statusText by mutableStateOf("Detectando hardware...")
    private set

  var useScreenFlashOverlay by mutableStateOf(false)

  private val torchCallback = object : CameraManager.TorchCallback() {
    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
      if (cameraId == targetCameraId) {
        isTorchOn = enabled
      }
    }
  }

  init {
    detectFlashlightHardware()
  }

  private fun detectFlashlightHardware() {
    try {
      val cameraIds = cameraManager.cameraIdList
      var foundId: String? = null

      // Busca el primer sensor disponible con flash LED trasero
      for (id in cameraIds) {
        val characteristics = cameraManager.getCameraCharacteristics(id)
        val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
        if (hasFlash) {
          foundId = id
          break
        }
      }

      if (foundId == null && cameraIds.isNotEmpty()) {
        foundId = cameraIds[0]
      }

      if (foundId != null) {
        targetCameraId = foundId
        val characteristics = cameraManager.getCameraCharacteristics(foundId)
        val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
        isFlashAvailable = hasFlash

        // El control fino de fuerza/brillo requiere Android 13+ (API Tiramisu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          val maxLevel = characteristics.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
          maxStrengthLevel = maxLevel
          supportsStrengthLevel = maxLevel > 1
          strengthLevel = if (maxLevel > 1) 3.coerceAtMost(maxLevel) else 1
        } else {
          maxStrengthLevel = 1
          supportsStrengthLevel = false
          strengthLevel = 1
        }

        statusText = if (hasFlash) {
          if (supportsStrengthLevel) {
            "Flash regulable disponible (Niveles del 1 al $maxStrengthLevel)"
          } else {
            "Flash disponible (Básico: Solo Encendido/Apagado)"
          }
        } else {
          "Sin flash trasero físico. Utiliza el Modo Pantalla Brillante."
        }

        cameraManager.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
      } else {
        isFlashAvailable = false
        statusText = "No se detectó hardware de cámara."
      }
    } catch (e: Exception) {
      isFlashAvailable = false
      statusText = "Error al inicializar: ${e.localizedMessage}"
    }
  }

  // Enciende o apaga la linterna aplicando la intensidad de hardware de Samsung
  fun toggleTorch(context: Context, newState: Boolean) {
    if (!isFlashAvailable) {
      isTorchOn = newState // Alternativa suave en pantalla
      return
    }

    val cameraId = targetCameraId ?: return
    try {
      if (newState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && supportsStrengthLevel) {
          cameraManager.turnOnTorchWithStrengthLevel(cameraId, strengthLevel)
        } else {
          cameraManager.setTorchMode(cameraId, true)
        }
      } else {
        cameraManager.setTorchMode(cameraId, false)
      }
      isTorchOn = newState
    } catch (e: Exception) {
      Toast.makeText(context, "Imposible encender flash: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
  }

  // Modifica la intensidad sobre la marcha si la linterna ya está encendida
  fun updateStrength(context: Context, level: Int) {
    val safeLevel = level.coerceIn(1, maxStrengthLevel)
    strengthLevel = safeLevel

    if (isTorchOn && isFlashAvailable) {
      val cameraId = targetCameraId ?: return
      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && supportsStrengthLevel) {
          cameraManager.turnOnTorchWithStrengthLevel(cameraId, safeLevel)
        }
      } catch (e: Exception) {
        Toast.makeText(context, "Error de intensidad: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
      }
    }
  }

  override fun onCleared() {
    super.onCleared()
    try {
      cameraManager.unregisterTorchCallback(torchCallback)
    } catch (e: Exception) {
      // Ignorar libremente
    }
  }
}

class FlashlightViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(FlashlightViewModel::class.java)) {
      @Suppress("UNCHECKED_CAST")
      return FlashlightViewModel(context) as T
    }
    throw IllegalArgumentException("ViewModel inválido")
  }
}

@Composable
fun FlashlightAppScreen(activity: MainActivity) {
  val context = LocalContext.current
  val viewModel: FlashlightViewModel = viewModel(
    factory = FlashlightViewModelFactory(context.applicationContext)
  )

  val isTorchOn = viewModel.isTorchOn
  val strengthLevel = viewModel.strengthLevel
  val maxStrengthLevel = viewModel.maxStrengthLevel
  val supportsStrength = viewModel.supportsStrengthLevel
  val haptic = LocalHapticFeedback.current

  // Se activa el brillo de pantalla máximo si el switch de pantalla está activo
  LaunchedEffect(isTorchOn, viewModel.useScreenFlashOverlay) {
    if (viewModel.useScreenFlashOverlay && isTorchOn) {
      activity.setScreenBrightness(1.0f)
    } else {
      activity.setScreenBrightness(-1.0f)
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color(0xFF07080D))
  ) {
    // Aura de resplandor ambiental interactivo que cambia con la slider de intensidad
    val auraScale by animateFloatAsState(
      targetValue = if (isTorchOn) (1.0f + (strengthLevel.toFloat() / maxStrengthLevel.toFloat()) * 0.4f) else 0.4f,
      animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessVeryLow),
      label = "auraScale"
    )

    val auraColor by animateColorAsState(
      targetValue = if (isTorchOn) Color(0x3DFFA000) else Color(0x0A000000),
      animationSpec = tween(500),
      label = "auraColor"
    )

    Box(
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(top = 100.dp)
        .size(360.dp)
        .graphicsLayer(scaleX = auraScale, scaleY = auraScale)
        .background(
          brush = Brush.radialGradient(
            colors = listOf(
              auraColor,
              Color.Transparent
            )
          ),
          shape = CircleShape
        )
    )

    Scaffold(
      containerColor = Color.Transparent,
      contentWindowInsets = WindowInsets.safeDrawing,
      modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
      ) {
        
        // CABECERA
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
          horizontalAlignment = Alignment.CenterHorizontally
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
          ) {
            Icon(
              imageVector = Icons.Default.Star,
              contentDescription = null,
              tint = if (isTorchOn) Color(0xFFFFB300) else Color(0xFF62667A),
              modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
              text = "LUMOS",
              fontSize = 28.sp,
              fontWeight = FontWeight.ExtraBold,
              color = Color.White,
              letterSpacing = 4.sp
            )
          }
          Text(
            text = "Control Avanzado de Linterna",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF72768D),
            letterSpacing = 1.sp,
            modifier = Modifier.padding(top = 4.dp)
          )
        }

        // ORBE CENTRAL GLOW CON EFECTO DE RESPIRACIÓN ANIMADO
        Spacer(modifier = Modifier.height(20.dp))
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(220.dp)
            .testTag("glow_orb")
        ) {
          val infiniteTransition = rememberInfiniteTransition(label = "pulse")
          val pulseScale by infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
              animation = tween(1500, easing = FastOutSlowInEasing),
              repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
          )

          val finalScale = if (isTorchOn) pulseScale else 1.0f

          Box(
            modifier = Modifier
              .size(180.dp)
              .graphicsLayer(scaleX = finalScale, scaleY = finalScale)
              .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                  colors = if (isTorchOn) {
                    listOf(Color(0x99FFC107), Color(0x1AFFF9C4))
                  } else {
                    listOf(Color(0xFF202230), Color(0xFF10111A))
                  }
                ),
                shape = CircleShape
              )
              .background(
                brush = Brush.verticalGradient(
                  colors = if (isTorchOn) {
                    listOf(Color(0xFFFFEA3A), Color(0xFFFF9100))
                  } else {
                    listOf(Color(0xFF131420), Color(0xFF090A10))
                  }
                ),
                shape = CircleShape
              )
              .shadow(
                elevation = if (isTorchOn) (20 + strengthLevel * 6).dp else 0.dp,
                shape = CircleShape,
                ambientColor = Color(0xFFFFD54F),
                spotColor = Color(0xFFFF8F00)
              ),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = Icons.Default.Star,
              contentDescription = "Flashlight Status Indicator",
              tint = if (isTorchOn) Color(0xFFFFFFFF) else Color(0xFF2C2F42),
              modifier = Modifier
                .size(72.dp)
                .graphicsLayer(
                  alpha = if (isTorchOn) {
                    (0.7f + (strengthLevel.toFloat() / maxStrengthLevel.toFloat()) * 0.3f)
                  } else {
                    0.3f
                  }
                )
            )
          }

          // Círculo de puntos indicativos de los niveles disponibles alrededor del orbe
          if (isTorchOn) {
            Canvas(modifier = Modifier.fillMaxSize()) {
              val center = size.width / 2
              val radius = 100.dp.toPx()
              val dotsCount = maxStrengthLevel.coerceAtLeast(1)
              for (i in 0 until dotsCount) {
                val angleRad = Math.toRadians((270.0 + (360.0 / dotsCount) * i))
                val x = center + radius * Math.cos(angleRad).toFloat()
                val y = center + radius * Math.sin(angleRad).toFloat()
                val dotColor = if (i < strengthLevel) Color(0xFFFFCA28) else Color(0x3DFFCA28)
                val dotRadius = if (i == strengthLevel - 1) 7.dp.toPx() else 4.dp.toPx()
                drawCircle(color = dotColor, radius = dotRadius, center = androidx.compose.ui.geometry.Offset(x, y))
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ESTADO DEL ENLACE DE HARDWARE (CÁMERA DETECTADA)
        Card(
          colors = CardDefaults.cardColors(containerColor = Color(0xFF131522)),
          shape = RoundedCornerShape(20.dp),
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF1F2236), RoundedCornerShape(20.dp))
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Box(
              modifier = Modifier
                .size(40.dp)
                .background(Color(0xFF1C1E30), CircleShape),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = Color(0xFF00E676),
                modifier = Modifier.size(20.dp)
              )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
              Text(
                text = viewModel.statusText,
                fontSize = 13.sp,
                color = Color.White,
                fontWeight = FontWeight.SemiBold
              )
              Text(
                text = if (viewModel.isFlashAvailable) "Utilizando hardware de cámara flash" else "No físico: Simulado con la luz de tu pantalla",
                fontSize = 11.sp,
                color = Color(0xFF868C9E)
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // INTERRUPTOR DE BOTÓN TÁCTIL PRINCIPAL (HÁPTICO AL TACTO)
        Box(
          modifier = Modifier
            .size(90.dp)
            .background(
              brush = Brush.verticalGradient(
                colors = if (isTorchOn) {
                  listOf(Color(0xFFFFB300), Color(0xFFFF8F00))
                } else {
                  listOf(Color(0xFF1D2033), Color(0xFF121422))
                }
              ),
              shape = CircleShape
            )
            .border(
              width = 2.dp,
              color = if (isTorchOn) Color(0xFFFFCA28) else Color(0xFF282B42),
              shape = CircleShape
            )
            .clip(CircleShape)
            .clickable {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              viewModel.toggleTorch(context, !isTorchOn)
            }
            .testTag("power_button"),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = "Botón de Encendido",
            tint = if (isTorchOn) Color.White else Color(0xFF5E627B),
            modifier = Modifier.size(36.dp)
          )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // REGULADOR DE INTENSIDAD (ESTILO TELÉFONO SAMSUNG)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF10121C), RoundedCornerShape(24.dp))
            .border(1.dp, Color(0xFF191C2D), RoundedCornerShape(24.dp))
            .padding(20.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Brillo de la Linterna",
              fontSize = 15.sp,
              fontWeight = FontWeight.Bold,
              color = Color.White
            )

            // Texto dinámico con el estatus del nivel de intensidad
            val textBadge = when {
              !supportsStrength -> "No Disponible"
              strengthLevel == 1 -> "Mínimo (Nivel 1)"
              strengthLevel == 2 -> "Bajo (Nivel 2)"
              strengthLevel == 3 -> "Medio (Nivel 3)"
              strengthLevel == 4 -> "Alto (Nivel 4)"
              else -> "Máximo (Nivel 5)"
            }
            val badgeColor = if (strengthLevel >= 5 && isTorchOn && supportsStrength) Color(0xFFFF5252) else Color(0xFFFFC107)

            Text(
              text = textBadge,
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              color = if (isTorchOn) badgeColor else Color(0xFF5E627B)
            )
          }

          Spacer(modifier = Modifier.height(16.dp))

          // Slider de hardware
          Slider(
            value = strengthLevel.toFloat(),
            onValueChange = { floatVal ->
              val intVal = floatVal.roundToInt()
              if (intVal != strengthLevel) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.updateStrength(context, intVal)
              }
            },
            valueRange = 1f..maxStrengthLevel.coerceAtLeast(2).toFloat(),
            steps = if (maxStrengthLevel > 2) maxStrengthLevel - 2 else 0,
            enabled = supportsStrength && isTorchOn,
            colors = SliderDefaults.colors(
              thumbColor = if (isTorchOn) Color(0xFFFFB300) else Color(0xFF4C4F69),
              activeTrackColor = if (isTorchOn) Color(0xFFFFC107) else Color(0x3B4C4F69),
              inactiveTrackColor = Color(0xFF1E2136),
              activeTickColor = Color(0x80000000),
              inactiveTickColor = Color(0xFF2C2F48)
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("intensity_slider")
          )

          // Advertencia proactiva en caso de nivel muy alto como hace Samsung
          if (!supportsStrength) {
            Text(
              text = "La regulación del flash LED físico requiere un dispositivo con Android 13+ que soporte control de intensidad por hardware. El control de brillo se simulará en pantalla.",
              fontSize = 11.sp,
              color = Color(0xFF6B6E80),
              modifier = Modifier.padding(top = 10.dp),
              lineHeight = 15.sp
            )
          } else if (strengthLevel >= maxStrengthLevel && isTorchOn) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = "Warning",
                tint = Color(0xFFFF5252),
                modifier = Modifier.size(16.dp)
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "Advertencia: El uso prolongado al máximo nivel puede recalentar el dispositivo.",
                fontSize = 11.sp,
                color = Color(0xFFFF7272),
                fontWeight = FontWeight.Medium
              )
            }
          } else {
            Text(
              text = "Desliza para cambiar la potencia de la linterna del LED.",
              fontSize = 11.sp,
              color = Color(0xFF6E7288),
              modifier = Modifier.padding(top = 10.dp)
            )
          }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // MODO PANTALLA BRILLANTE (Alternativa inmersiva total)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF10121C), RoundedCornerShape(24.dp))
            .border(1.dp, Color(0xFF191C2D), RoundedCornerShape(24.dp))
            .padding(20.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = Color(0xFF4081FF),
                modifier = Modifier.size(20.dp)
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "Modo Pantalla Brillante",
                  fontSize = 14.sp,
                  fontWeight = FontWeight.Bold,
                  color = Color.White
                )
                Text(
                  text = "Usa toda la pantalla en blanco para iluminar",
                  fontSize = 11.sp,
                  color = Color(0xFF71758B)
                )
              }
            }
            Switch(
              checked = viewModel.useScreenFlashOverlay,
              onCheckedChange = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.useScreenFlashOverlay = it
              },
              colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF4081FF),
                checkedTrackColor = Color(0x3B4081FF),
                uncheckedThumbColor = Color(0xFF4C4F69),
                uncheckedTrackColor = Color(0xFF1D2034)
              ),
              modifier = Modifier.testTag("screen_flash_switch")
            )
          }
        }

        Spacer(modifier = Modifier.height(30.dp))
      }
    }

    // OVERLAY DE ACCION INMERSIVA DE PANTALLA COMPLETA
    AnimatedVisibility(
      visible = viewModel.useScreenFlashOverlay && isTorchOn,
      enter = fadeIn(animationSpec = tween(600)),
      exit = fadeOut(animationSpec = tween(400))
    ) {
      val alphaLevel = (strengthLevel.toFloat() / maxStrengthLevel.toFloat()).coerceIn(0.15f, 1.0f)
      val displayColor = Color(255, 244, 201, (alphaLevel * 255).roundToInt())

      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black)
          .background(displayColor)
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
          ) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.toggleTorch(context, false)
          },
        contentAlignment = Alignment.Center
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center
        ) {
          Icon(
            imageVector = Icons.Default.Star,
            contentDescription = null,
            tint = Color(0xFF332F20),
            modifier = Modifier
              .size(90.dp)
              .scale(1f + alphaLevel * 0.2f)
          )
          Spacer(modifier = Modifier.height(20.dp))
          Text(
            text = "MODO LINTERNA DE PANTALLA",
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF423B2A),
            letterSpacing = 2.sp
          )
          Text(
            text = "Brillo de pantalla al ${(alphaLevel * 100).roundToInt()}% • Intensidad $strengthLevel",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF6B5C3D),
            modifier = Modifier.padding(top = 4.dp)
          )
          Spacer(modifier = Modifier.height(40.dp))
          Button(
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              viewModel.toggleTorch(context, false)
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0x3B000000)),
            shape = RoundedCornerShape(30.dp)
          ) {
            Text(
              text = "TOCA PARA APAGAR",
              color = Color(0xFF554B35),
              fontWeight = FontWeight.Bold,
              fontSize = 11.sp,
              letterSpacing = 1.sp
            )
          }
        }
      }
    }
  }
}