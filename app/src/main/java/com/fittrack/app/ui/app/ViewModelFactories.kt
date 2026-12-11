package com.fittrack.app.ui.app

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fittrack.app.di.AppContainer
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.ui.dashboard.DashboardViewModel
import com.fittrack.app.ui.workout.ExercisePickerViewModel
import com.fittrack.app.ui.workout.ExerciseEditorViewModel
import com.fittrack.app.ui.workout.WorkoutBlockViewModel
import com.fittrack.app.ui.workout.WorkoutLogViewModel
import com.fittrack.app.ui.food.FoodEditorViewModel
import com.fittrack.app.ui.food.FoodLibraryViewModel
import com.fittrack.app.ui.food.FoodPickerViewModel
import java.time.LocalDate
import com.fittrack.app.ui.profile.ProfileFormMode
import com.fittrack.app.ui.profile.ProfileFormViewModel
import com.fittrack.app.ui.profile.ProfileOverviewViewModel
import com.fittrack.app.ui.settings.SettingsViewModel
import com.fittrack.app.ui.targets.TargetsViewModel
import com.fittrack.app.ui.weight.WeightHistoryViewModel

/** The manual-DI container, provided once at the root (no global singletons in screens). */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** ViewModel factories built from the container (manual DI, DECISIONS D-04). */
object ViewModelFactories {

    fun app(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { AppViewModel(c.profileRepository, c.settingsRepository, c.repairInitialWeight) { c.seedStarterFoods() } }
    }

    fun profileForm(c: AppContainer, mode: ProfileFormMode): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            ProfileFormViewModel(mode, c.profileRepository, c.settingsRepository, c.createProfile, c.profileTargets, c.clock, c.ids)
        }
    }

    fun profileOverview(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            ProfileOverviewViewModel(c.profileRepository, c.weightRepository, c.settingsRepository, c.storageNotices, c.profileTargets, c.clock)
        }
    }

    fun targets(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { TargetsViewModel(c.profileRepository, c.weightRepository, c.profileTargets, c.targetCalculator.policy, c.clock) }
    }

    fun weightHistory(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            WeightHistoryViewModel(c.weightRepository, c.profileRepository, c.settingsRepository, c.profileTargets, c.clock, c.ids)
        }
    }

    fun settings(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { SettingsViewModel(c.settingsRepository, c.profileRepository) }
    }

    fun foodLibrary(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { FoodLibraryViewModel(c.foodLibraryRepository, c.favouritesRepository) }
    }

    fun foodEditor(c: AppContainer, foodId: String?): ViewModelProvider.Factory = viewModelFactory {
        initializer { FoodEditorViewModel(foodId, c.foodLibraryRepository, c.clock, c.ids) }
    }

    fun foodPicker(c: AppContainer, date: LocalDate, meal: Meal): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            FoodPickerViewModel(date, meal, c.foodLibraryRepository, c.favouritesRepository, c.foodLogRepository, c.clock, c.ids, c.clock.zone)
        }
    }

    fun dashboard(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            DashboardViewModel(
                LocalDate.now(c.clock), c.foodLogRepository, c.foodLibraryRepository, c.workoutRepository,
                c.profileRepository, c.weightRepository, c.settingsRepository, c.storageNotices, c.profileTargets, c.clock, c.clock.zone,
            )
        }
    }

    fun workoutLog(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { WorkoutLogViewModel(LocalDate.now(c.clock), c.workoutRepository, c.profileRepository, c.clock) }
    }

    fun exercisePicker(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { ExercisePickerViewModel(c.exerciseLibraryRepository) }
    }

    fun exerciseEditor(c: AppContainer, exerciseId: String?): ViewModelProvider.Factory = viewModelFactory {
        initializer { ExerciseEditorViewModel(exerciseId, c.exerciseLibraryRepository, c.ids) }
    }

    fun workoutBlock(c: AppContainer, date: LocalDate, exerciseId: String?, entryId: String?): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            WorkoutBlockViewModel(
                date, exerciseId, entryId, c.exerciseLibraryRepository, c.workoutRepository, c.profileRepository,
                c.weightRepository, c.settingsRepository, c.profileTargets, c.clock, c.clock.zone, c.ids,
            )
        }
    }
}
