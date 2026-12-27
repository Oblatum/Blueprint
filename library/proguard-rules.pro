# Consumer rules: applied to every app that depends on Blueprint.
# Keep Gson-serialized request/response DTOs and reflectively recreated Fragments.
-keep class dev.jahir.blueprint.data.requests.apptracker.** { *; }
-keep class dev.jahir.blueprint.data.models.AppIconDTO { *; }
-keep class dev.jahir.blueprint.data.models.AppInfoDTO { *; }
-keep class dev.jahir.blueprint.data.models.AppIconUploadUrlResponse { *; }
-keep class dev.jahir.blueprint.data.models.RequestManagerResponse { *; }
-keep class dev.jahir.blueprint.ui.fragments.dialogs.IconDialog { *; }
-keep class dev.jahir.blueprint.ui.fragments.dialogs.ChangelogBottomSheetDialogFragment { *; }
