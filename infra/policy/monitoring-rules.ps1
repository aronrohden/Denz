$forbiddenAzureRmType = '\A(?:azurerm_application_insights.*|azurerm_log_analytics_.*|azurerm_monitor_diagnostic_setting)\z'
$forbiddenArmType = '\A(?:Microsoft\.Insights/(?:components|diagnosticSettings|webtests)(?:/[^@]+)?|Microsoft\.OperationalInsights/[^@]+)(?:@[^@]+)?\z'
$forbiddenSetting = '\AAPPLICATIONINSIGHTS_[\w.-]*\z'
$terraformIdentifier = '[\p{L}\p{Nl}_][\p{L}\p{Nl}\p{M}\p{Nd}\p{Pc}-]*'
