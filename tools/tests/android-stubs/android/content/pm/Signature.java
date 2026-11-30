package android.content.pm;

public class Signature {
    private final byte[] mSignature;

    public Signature(byte[] signature) {
        this.mSignature = signature == null ? new byte[0] : signature.clone();
    }

    public byte[] toByteArray() {
        return mSignature;
    }
}
