// run元数据描述类
    public class RunDescriptor {
         final long offset;
         final int length;

        RunDescriptor(long offset, int length) {
            this.offset = offset;
            this.length = length;
        }
    }