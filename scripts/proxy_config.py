import os

# This can also be replaced with another IP address.
USE_SSL = True
REMOTE_HOST = "localhost"
REMOTE_PORT = 443

if os.getenv('MITM_REMOTE_HOST') != None:
    REMOTE_HOST = os.getenv('MITM_REMOTE_HOST')
if os.getenv('MITM_REMOTE_PORT') != None:
    REMOTE_PORT = int(os.getenv('MITM_REMOTE_PORT'))
mitm_use_ssl = os.getenv('MITM_USE_SSL')
if mitm_use_ssl is not None:
    normalized_use_ssl = mitm_use_ssl.strip().lower()
    if normalized_use_ssl in ('true', '1', 'yes'):
        USE_SSL = True
    elif normalized_use_ssl in ('false', '0', 'no'):
        USE_SSL = False
    elif normalized_use_ssl:
        raise ValueError(
            "MITM_USE_SSL must be true/1/yes or false/0/no; "
            f"got {mitm_use_ssl!r}"
        )

print('MITM Remote Host: ' + REMOTE_HOST)
print('MITM Remote Port: ' + str(REMOTE_PORT))
print('MITM Use SSL ' + str(USE_SSL))
