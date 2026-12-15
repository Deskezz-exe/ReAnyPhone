# Environment of every shell inside the phone's Linux. Non-interactive shells read this file through BASH_ENV.

# Python packages go wherever the agent installs them; there is no system Python to protect here.
export PIP_BREAK_SYSTEM_PACKAGES=1
export DO_NOT_TRACK=1
export DSH_TELEMETRY_DISABLED=1
# proot only imitates hard links, and packages that pnpm links from its store that way do not load.
export pnpm_config_package_import_method=copy

# Written by the app: the chosen speech recognition model and similar settings.
if [ -f /etc/reanyphone/env ]; then
  . /etc/reanyphone/env
fi
