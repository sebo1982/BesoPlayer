package be.sebo.besoplayer.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Mesure le démarrage à froid de BesoPlayer jusqu'à l'accueil (26/11/2026), dans les deux affichages :
 * - « sansCompilation » : premier lancement juste après l'installation, rien de compilé d'avance ;
 * - « avecProfil » : après la compilation par le profil intégré à l'APK (au repos de l'appareil, ou forcée).
 * Version mesurée : « benchmark », construite comme la version finale (même optimiseur, mêmes règles).
 * ./gradlew :baselineprofile:connectedBenchmarkAndroidTest
 *   -Pandroid.testInstrumentationRunnerArguments.class=be.sebo.besoplayer.baselineprofile.StartupBenchmark
 *   -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class StartupBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun a_telephoneSansCompilation() = demarrer(Affichage.TELEPHONE, CompilationMode.None())

    @Test
    fun b_telephoneAvecProfil() = demarrer(Affichage.TELEPHONE, CompilationMode.Partial(BaselineProfileMode.Require))

    @Test
    fun c_teleSansCompilation() = demarrer(Affichage.TELE, CompilationMode.None())

    @Test
    fun d_teleAvecProfil() = demarrer(Affichage.TELE, CompilationMode.Partial(BaselineProfileMode.Require))

    private fun demarrer(affichage: Affichage, compilation: CompilationMode) = rule.measureRepeated(
        packageName = PAQUET,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.COLD,
        iterations = 12,
        setupBlock = {
            preparerAffichage(affichage)
            pressHome()
        }
    ) {
        startActivityAndWait()
        attendreAccueil()
    }
}
