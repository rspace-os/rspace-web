package com.researchspace.repository.spi;

import java.io.File;

/**
 * Top level interface for data repository integration. This is loosely an abstraction over RSpace
 * repository implementations - Dataverse, Figshare and DSpace.
 */
public interface IRepository {

  /**
   * Null implementation that does nothing, but avoids the need for null-checks when using in a test
   * environment.
   */
  IRepository NULL_OPS =
      new IRepository() {

        @Override
        public RepositoryOperationResult submitDeposit(
            IDepositor depositor,
            File toDeposit,
            SubmissionMetadata metadata,
            RepositoryConfig repoCfg) {
          return new RepositoryOperationResult(false, "noops", null, null);
        }

        @Override
        public RepositoryOperationResult testConnection(RepositoryConfig repoCfg) {
          return new RepositoryOperationResult(false, "noops", null, null);
        }

        @Override
        public RepositoryConfigurer getConfigurer(RepositoryConfig repoCfg) {
          return RepositoryConfigurer.NULL_OPS;
        }
      };

  /**
   * Performs the submission of the deposit
   *
   * @param depositor the User performing the deposit
   * @param toDeposit the file to deposit to the archive
   * @param metadata a {@link SubmissionMetadata}
   * @param repoCfg the connection details and credentials of the user making the deposit
   * @throws RepositoryDepositException - wraps any low level implementation exception.
   */
  RepositoryOperationResult submitDeposit(
      IDepositor depositor, File toDeposit, SubmissionMetadata metadata, RepositoryConfig repoCfg);

  /**
   * Should be a read-only, quick operation that verifies connection to the repository
   *
   * @param repoCfg the connection details and credentials to test
   * @return the outcome, with a message for the user
   */
  RepositoryOperationResult testConnection(RepositoryConfig repoCfg);

  /**
   * Gets an object to help configure the repository submission.
   *
   * @param repoCfg the connection details and credentials used for any lookups it makes
   */
  RepositoryConfigurer getConfigurer(RepositoryConfig repoCfg);
}
