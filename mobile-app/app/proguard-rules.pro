# Bouncy Castle is used only through its lightweight APIs (no JCA provider registration), so R8
# can strip the unused provider. Its LDAP cert-store classes reference javax.naming, which
# Android does not have.
-dontwarn javax.naming.**

# Keep line numbers readable in crash reports from the field.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
