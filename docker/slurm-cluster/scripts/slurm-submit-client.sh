#!/bin/bash
# slurm-submit-client: submits more tasks than MaxJobCount as array jobs, a target number at a time (--help).
exec java -cp '/opt/slurm-submit-client/slurm-submit-client.jar:/opt/slurm-submit-client/lib/*' \
  com.scivicslab.slurmsubmit.Main "$@"
