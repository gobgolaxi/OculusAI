package me.everyone.oculusai.movement;

/** Movement differences between client versions. */
public enum Physics {
    /** 1.21.2 - 1.21.4 */
    V1_21_4(false, false, false, false),
    /** 1.21.5 - 1.21.8 */
    V1_21_5(true, false, false, false),
    /** 1.21.9 - 1.21.10 */
    V1_21_9(true, true, false, false),
    /** 1.21.11 */
    V1_21_11(true, true, true, false),
    /** 26.1 - 26.2 */
    V26(true, true, true, true),
    /** 26.3: resting on a bouncy block no longer bounces. */
    V26_3(true, true, true, true);

    /** Normalised keyboard input, joint horizontal dead zone, blocks touched one axis at a time. */
    final boolean modern;
    /** Blocks are touched all along the way, not only where each axis of the move ends. */
    final boolean sweeping;
    /** Double precision sine lookup, gliding through vines. */
    final boolean precise;
    /** Reworked fluid scan and block restitution. */
    final boolean reworked;

    private static final float[] SIN_OLD = new float[65536];
    private static final float[] SIN_NEW = new float[65536];
    private static final double SCALE = 10430.378350470453D;

    static {
        for (int i = 0; i < 65536; i++) {
            SIN_OLD[i] = (float) Math.sin(i * Math.PI * 2.0D / 65536.0D);
            SIN_NEW[i] = (float) Math.sin(i / SCALE);
        }
    }

    Physics(boolean modern, boolean sweeping, boolean precise, boolean reworked) {
        this.modern = modern;
        this.sweeping = sweeping;
        this.precise = precise;
        this.reworked = reworked;
    }

    float sin(float radians) {
        return precise ? SIN_NEW[(int) ((long) (radians * SCALE) & 65535L)]
                : SIN_OLD[(int) (radians * 10430.378F) & 65535];
    }

    float cos(float radians) {
        return precise ? SIN_NEW[(int) ((long) (radians * SCALE + 16384.0D) & 65535L)]
                : SIN_OLD[(int) (radians * 10430.378F + 16384.0F) & 65535];
    }

    /** Physics of a client protocol, or null when that version has not been verified. */
    public static Physics forProtocol(int protocol) {
        return switch (protocol) {
            case 768, 769 -> V1_21_4;
            case 770, 771, 772 -> V1_21_5;
            case 773 -> V1_21_9;
            case 774 -> V1_21_11;
            case 775, 776 -> V26;
            case 777 -> V26_3;
            default -> null;
        };
    }
}
